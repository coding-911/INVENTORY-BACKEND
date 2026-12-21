package kr.co.unipoint.asset.importing.web;

import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.IdempotencyExecutor;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.importing.application.AttachmentService;
import kr.co.unipoint.asset.importing.application.AttachmentService.OpenedAttachment;
import kr.co.unipoint.asset.importing.application.UploadCommand;
import kr.co.unipoint.asset.importing.domain.AttachmentTargetType;
import kr.co.unipoint.asset.importing.web.response.AttachmentResponse;
import kr.co.unipoint.asset.importing.web.response.ImportingResponseMapper;
import kr.co.unipoint.asset.user.api.LoginUser;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 증빙 첨부 (API 목록 "첨부 파일 목록·올리기", #104). 목록은 모두, 올리기는 {@code DOCUMENT_MANAGE}. 열기는 {@code COST_VIEW}가 있거나 자기가
 * 올린 첨부만(INV-86)이라 응답의 {@code canOpen}으로 알린다.
 */
@RestController
@RequestMapping("/api/v1/importing/attachment")
class AttachmentController {

    private static final String COST_VIEW = "COST_VIEW";

    private final AttachmentService service;
    private final ImportingResponseMapper mapper;
    private final IdempotencyExecutor idempotency;

    AttachmentController(AttachmentService service, ImportingResponseMapper mapper, IdempotencyExecutor idempotency) {
        this.service = service;
        this.mapper = mapper;
        this.idempotency = idempotency;
    }

    /**
     * 한 대상에 붙은, 떼지 않은 첨부. 올린 순서로 페이지(정렬은 받지 않는다). 문서 하나에 수백 개(장비별 사진 등)가 붙을 수 있어 페이지로 준다.
     * 대상이 없거나 삭제됐으면 404.
     */
    @GetMapping
    ApiResponse<PageResponse<AttachmentResponse>> list(
            @AuthenticationPrincipal LoginUser user,
            @RequestParam AttachmentTargetType targetType,
            @RequestParam UUID targetId,
            @ParameterObject Pageable pageable) {
        boolean costView = user.permissions().contains(COST_VIEW);
        return ApiResponse.ok(PageResponse.from(service.list(targetType, targetId, pageable)
                .map(a -> mapper.toResponse(a, costView || a.uploadedBy().id().equals(user.id())))));
    }

    /**
     * 파일 하나를 붙인다({@link AttachmentService#upload}). 문서 상태·월 마감과 상관없다. 같은 내용의 첨부가 이미 있으면 400
     * {@code CONFIRMATION_REQUIRED}({@code details.warnings[0].attachments}에 그 첨부와 문서)이고, {@code confirmedWarnings=FILE_DUPLICATE}로
     * 다시 보내면 별도 파일로 저장한다. 201.
     *
     * @param file PDF·JPG·JPEG·PNG, 20MB까지. 확장자와 내용이 같은 형식이어야 한다
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('DOCUMENT_MANAGE')")
    @SuppressWarnings("unchecked")
    ResponseEntity<ApiResponse<AttachmentResponse>> upload(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @RequestPart("file") MultipartFile file,
            @RequestParam AttachmentTargetType targetType,
            @RequestParam UUID targetId,
            @RequestParam(required = false) @Size(max = 1000) String note,
            @RequestParam(required = false) Set<String> confirmedWarnings) {
        byte[] content = bytes(file);
        String trimmedNote = note == null || note.isBlank() ? null : note.strip();
        UploadCommand command = new UploadCommand(
                targetType, targetId, file.getOriginalFilename(), content, trimmedNote, confirmedWarnings);
        // 같은 키로 다른 파일을 보내면 막도록 파일 내용 해시를 요청 내용에 넣는다.
        UploadKey request = new UploadKey(
                targetType,
                targetId,
                command.originalName(),
                sha256(content),
                trimmedNote,
                command.confirmedWarnings());
        // 올린 본인은 자기 첨부를 연다(INV-86).
        boolean canOpen = true;
        return (ResponseEntity<ApiResponse<AttachmentResponse>>) idempotency.execute(
                key,
                user.id(),
                "importing.attachment.upload",
                request,
                () -> ResponseEntity.status(HttpStatus.CREATED)
                        .body(ApiResponse.created(mapper.toResponse(service.upload(command, user.id()), canOpen))));
    }

    /**
     * 첨부 파일 내용(열기·내려받기, INV-86). 공통 응답 틀 대신 파일 자체를 보낸다(오류는 공통 틀). {@code COST_VIEW}가 있거나 자기가 올린 첨부여야 하고 아니면 403. 떼어
     * 냈거나 대상 문서가 없거나 삭제됐으면 404. 디스크에 파일이 없으면 500 {@code INTERNAL_ERROR}이고 감사 권한자에게 알림({@code
     * ATTACHMENT_MISSING})이 간다.
     *
     * @param disposition {@code inline}(기본, 브라우저에서 미리 보기) 또는 {@code attachment}(내려받기)
     */
    @GetMapping("/{id}/content")
    ResponseEntity<Resource> content(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @RequestParam(defaultValue = "inline") Disposition disposition) {
        OpenedAttachment opened = service.open(id, user.id(), user.permissions().contains(COST_VIEW));
        ContentDisposition header = (disposition == Disposition.attachment
                        ? ContentDisposition.attachment()
                        : ContentDisposition.inline())
                .filename(opened.view().originalName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(opened.view().contentType()))
                .contentLength(opened.view().sizeBytes())
                .header(HttpHeaders.CONTENT_DISPOSITION, header.toString())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                // 올린 PDF가 브라우저에서 스크립트를 돌리거나 다른 곳을 부르지 못하게 한다. 인라인 스타일만 허용해
                // 브라우저가 이미지를 가운데 놓는 기본 보기가 깨지지 않게 한다(스크립트는 sandbox로 막혀 있다).
                .header("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; sandbox")
                .body(opened.content());
    }

    /**
     * 첨부를 뗀다(#104). 소프트 삭제이고 되돌리지 않는다(잘못 떼면 다시 올린다). 디스크 파일은 지우지 않는다. 문서 상태·월 마감과 상관없다. 첨부는 올린 뒤 바뀌지
     * 않아 {@code version}이 없고(1.6의 예외), 다시 보내면 404라 중복 요청 키도 받지 않는다. 없거나 이미 뗐거나 대상 문서가 없거나 삭제됐으면 404.
     */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('DOCUMENT_MANAGE')")
    ApiResponse<Void> detach(@AuthenticationPrincipal LoginUser user, @PathVariable UUID id) {
        service.detach(id, user.id());
        return ApiResponse.ok(null);
    }

    /** 열기 방식. 소문자는 HTTP 헤더 값과 같게 쓰려는 것이다. */
    enum Disposition {
        inline,
        attachment
    }

    private static byte[] bytes(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 중복 요청 키 비교용 요청 내용. */
    record UploadKey(
            AttachmentTargetType targetType,
            UUID targetId,
            String originalName,
            String contentHash,
            String note,
            Set<String> confirmedWarnings) {}
}
