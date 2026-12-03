package kr.co.unipoint.asset.project.web;

import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.IdempotencyExecutor;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.project.application.TradeDocumentFilter;
import kr.co.unipoint.asset.project.application.TradeDocumentService;
import kr.co.unipoint.asset.project.application.TradeDocumentUpdate;
import kr.co.unipoint.asset.project.domain.TradeDocumentFields;
import kr.co.unipoint.asset.project.domain.TradeDocumentStatus;
import kr.co.unipoint.asset.project.domain.TradeLineFields;
import kr.co.unipoint.asset.project.domain.TradeType;
import kr.co.unipoint.asset.project.web.request.TradeDocumentCreateRequest;
import kr.co.unipoint.asset.project.web.request.TradeDocumentUpdateRequest;
import kr.co.unipoint.asset.project.web.request.VersionRequest;
import kr.co.unipoint.asset.project.web.response.ProjectResponseMapper;
import kr.co.unipoint.asset.project.web.response.TradeDocumentResponse;
import kr.co.unipoint.asset.user.api.LoginUser;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.SortDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 거래 문서 목록·상세·등록·수정·삭제·확정 (API 목록 "거래 문서 …"). 조회는 로그인한 누구나, 나머지는 {@code DOCUMENT_MANAGE}(권한 매트릭스 2절). 기준일
 * 이전 처리 수량은 {@code STOCK_ADJUST}도 있어야 바꿀 수 있다. 확정은 {@code Idempotency-Key}가 필수다. 금액(단가)은 cost 묶음에서 더한다.
 */
@RestController
@RequestMapping("/api/v1/project/trade-document")
class TradeDocumentController {

    private static final String STOCK_ADJUST = "STOCK_ADJUST";
    private static final String RECORD_CORRECT = "RECORD_CORRECT";

    private final TradeDocumentService documentService;
    private final IdempotencyExecutor idempotency;
    private final ProjectResponseMapper mapper;

    TradeDocumentController(
            TradeDocumentService documentService, IdempotencyExecutor idempotency, ProjectResponseMapper mapper) {
        this.documentService = documentService;
        this.idempotency = idempotency;
        this.mapper = mapper;
    }

    /**
     * 삭제된 문서는 나오지 않는다. 품목은 넣지 않는다.
     *
     * @param status 상태, 여러 개 가능
     * @param documentNo 문서번호에 들어 있는 글자
     * @param documentDateFrom 문서일 시작(포함)
     * @param documentDateTo 문서일 끝(포함)
     * @param productId 이 제품의 품목이 있는 문서
     * @param hasRemaining true면 잔량이 남은 품목이 있는 문서, false면 없는 문서
     * @param pageable 정렬할 수 있는 항목: documentDate, documentNo, createdAt. 기본 documentDate 내림차순
     */
    @GetMapping
    ApiResponse<PageResponse<TradeDocumentResponse>> list(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) TradeType tradeType,
            @RequestParam(required = false) UUID partnerId,
            @RequestParam(required = false) List<TradeDocumentStatus> status,
            @RequestParam(required = false) String documentNo,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate documentDateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate documentDateTo,
            @RequestParam(required = false) UUID productId,
            @RequestParam(required = false) Boolean hasRemaining,
            @ParameterObject @SortDefault(sort = "documentDate", direction = Sort.Direction.DESC) Pageable pageable) {
        TradeDocumentFilter filter = new TradeDocumentFilter(
                projectId,
                tradeType,
                partnerId,
                status,
                documentNo,
                documentDateFrom,
                documentDateTo,
                productId,
                hasRemaining);
        return ApiResponse.ok(
                PageResponse.from(documentService.list(filter, pageable).map(mapper::toResponse)));
    }

    /**
     * 작성 중으로 등록한다. 프로젝트가 진행 중이 아니거나 거래처·제품이 없거나 사용 중지면 400, 같은 거래처에 같은 문서번호가 있으면(삭제된 문서 포함) 400 {@code
     * DOCUMENT_NO_DUPLICATE}(INV-31, {@code details}에 기존 문서).
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('DOCUMENT_MANAGE')")
    ApiResponse<TradeDocumentResponse> create(
            @AuthenticationPrincipal LoginUser user, @Valid @RequestBody TradeDocumentCreateRequest request) {
        TradeDocumentFields header = new TradeDocumentFields(
                request.projectId(), request.partnerId(), request.documentNo(), request.documentDate(), request.note());
        List<TradeLineFields> lines = request.lines().stream()
                .map(line -> new TradeLineFields(line.productId(), line.quantity(), line.route(), line.note()))
                .toList();
        return ApiResponse.created(
                mapper.toResponse(documentService.create(request.tradeType(), header, lines, user.id())));
    }

    /** 품목·잔량을 넣는다. 삭제된 문서도 준다({@code deletedAt}·{@code deletedBy}). */
    @GetMapping("/{id}")
    ApiResponse<TradeDocumentResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(mapper.toResponse(documentService.get(id)));
    }

    /**
     * 재고 원장 처리 규칙 11절. 완료 문서는 메모만, 취소 문서는 못 고친다(400 {@code TRADE_DOCUMENT_STATE_INVALID}). 처리된 수량보다 적게 줄이면 400
     * {@code TRADE_LINE_REDUCE_BLOCKED}. 확정 문서의 거래처·프로젝트는 {@code RECORD_CORRECT}가 있어야 하고(없으면 403) 처리가 있으면 400 {@code
     * TRADE_DOCUMENT_HAS_PROCESSING}. 기준일 이전 처리 수량은 {@code STOCK_ADJUST}가 있어야 하고(없으면 403), 마감된 달이 있으면 400 {@code
     * PERIOD_CLOSED}(INV-55).
     */
    @PatchMapping("/{id}")
    @PreAuthorize("hasAuthority('DOCUMENT_MANAGE')")
    ApiResponse<TradeDocumentResponse> update(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody TradeDocumentUpdateRequest request) {
        TradeDocumentFields header = new TradeDocumentFields(
                request.projectId(), request.partnerId(), request.documentNo(), request.documentDate(), request.note());
        List<TradeDocumentUpdate.LineUpdate> lines = request.lines() == null
                ? null
                : request.lines().stream()
                        .map(line -> new TradeDocumentUpdate.LineUpdate(
                                line.id(),
                                new TradeLineFields(line.productId(), line.quantity(), line.route(), line.note()),
                                line.openingFulfilledQuantity()))
                        .toList();
        TradeDocumentUpdate update = new TradeDocumentUpdate(request.version(), header, lines);
        boolean canAdjustStock = user.permissions().contains(STOCK_ADJUST);
        boolean canCorrectRecord = user.permissions().contains(RECORD_CORRECT);
        return ApiResponse.ok(
                mapper.toResponse(documentService.update(id, update, canAdjustStock, canCorrectRecord, user.id())));
    }

    /** 작성 중·확정이고 처리가 없는 문서만 지운다. 아니면 400 {@code TRADE_DOCUMENT_STATE_INVALID}. */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('DOCUMENT_MANAGE')")
    ApiResponse<Void> delete(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody VersionRequest request) {
        documentService.delete(id, request.version(), user.id());
        return ApiResponse.ok(null);
    }

    /** 작성 중 → 확정. 작성 중이 아니면 400 {@code TRADE_DOCUMENT_STATE_INVALID}, 품목이 없으면 400. */
    @PostMapping("/{id}/confirm")
    @PreAuthorize("hasAuthority('DOCUMENT_MANAGE')")
    @SuppressWarnings("unchecked")
    ResponseEntity<ApiResponse<TradeDocumentResponse>> confirm(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody VersionRequest request) {
        return (ResponseEntity<ApiResponse<TradeDocumentResponse>>) idempotency.execute(
                key,
                user.id(),
                "project.tradeDocument.confirm",
                new ConfirmRequest(id, request.version()),
                () -> ResponseEntity.ok(
                        ApiResponse.ok(mapper.toResponse(documentService.confirm(id, request.version(), user.id())))));
    }

    /** 중복 요청 키 비교용(경로의 id 포함). */
    private record ConfirmRequest(UUID id, int version) {}
}
