package kr.co.unipoint.asset.importing.application;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.admin.api.Notifications;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.importing.application.AttachmentQueries.StoredAttachment;
import kr.co.unipoint.asset.importing.domain.AttachmentTargetType;
import kr.co.unipoint.asset.importing.domain.Attachments;
import kr.co.unipoint.asset.importing.domain.Attachments.NewAttachment;
import kr.co.unipoint.asset.importing.domain.FileFormat;
import kr.co.unipoint.asset.project.api.ProjectLookup;
import kr.co.unipoint.asset.user.api.Auditors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 증빙 첨부 (#104, INV-86). 문서 상태·월 마감과 상관없이 붙인다(수량·금액이 아니므로). */
@Service
public class AttachmentService {

    private static final Logger log = LoggerFactory.getLogger(AttachmentService.class);

    /** 파일당 최대 크기 20MB({@code ck_files_3}). */
    public static final long MAX_BYTES = 20L * 1024 * 1024;

    static final String FILE_DUPLICATE = "FILE_DUPLICATE";

    /** {@code importing.files.original_name} 길이. */
    static final int MAX_NAME_LENGTH = 300;

    private final Attachments attachments;
    private final AttachmentQueries queries;
    private final AttachmentStorage storage;
    private final ProjectLookup projects;
    private final Notifications notifications;
    private final Auditors auditors;
    private final Clock clock;

    AttachmentService(
            Attachments attachments,
            AttachmentQueries queries,
            AttachmentStorage storage,
            ProjectLookup projects,
            Notifications notifications,
            Auditors auditors,
            Clock clock) {
        this.attachments = attachments;
        this.queries = queries;
        this.storage = storage;
        this.projects = projects;
        this.notifications = notifications;
        this.auditors = auditors;
        this.clock = clock;
    }

    /** 한 대상에 붙은 첨부. 대상이 없거나 삭제됐으면 404. */
    @Transactional(readOnly = true)
    public Page<AttachmentView> list(AttachmentTargetType targetType, UUID targetId, Pageable pageable) {
        requireTarget(targetType, targetId, false);
        return queries.findByTarget(targetType, targetId, pageable);
    }

    /**
     * 검사 순서: 크기(400 {@code FILE_EMPTY}·{@code FILE_TOO_LARGE}) → 이름 길이(400 {@code VALIDATION_FAILED}, 300자) → 형식(400 {@code FILE_TYPE_NOT_ALLOWED}) → 대상(404, 문서 행을
     * 공유 잠금해 붙이는 동안 삭제를 막는다) → 같은 내용(400 {@code CONFIRMATION_REQUIRED}, 확인하면 계속). 파일을 먼저 쓰고 행을 넣으며, 트랜잭션이
     * 롤백되면 쓴 파일을 지운다.
     */
    @Transactional
    public AttachmentView upload(UploadCommand command, UUID actorId) {
        byte[] content = command.content();
        if (content.length == 0) {
            throw new BusinessException(ErrorCode.FILE_EMPTY, Map.of("maxBytes", MAX_BYTES));
        }
        if (content.length > MAX_BYTES) {
            throw new BusinessException(ErrorCode.FILE_TOO_LARGE, Map.of("maxBytes", MAX_BYTES));
        }
        if (command.originalName().length() > MAX_NAME_LENGTH) {
            throw BusinessException.invalidField("file", "Size", "파일 이름은 %d자까지 쓸 수 있습니다".formatted(MAX_NAME_LENGTH));
        }
        FileFormat format = FileFormat.detect(command.originalName(), content)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.FILE_TYPE_NOT_ALLOWED, Map.of("allowedExtensions", FileFormat.ALLOWED_EXTENSIONS)));
        requireTarget(command.targetType(), command.targetId(), true);

        String hash = sha256(content);
        if (!command.confirmedWarnings().contains(FILE_DUPLICATE)) {
            List<AttachmentView> same = queries.findByContentHash(hash);
            if (!same.isEmpty()) {
                throw new BusinessException(
                        ErrorCode.CONFIRMATION_REQUIRED,
                        Map.of(
                                "warnings",
                                List.of(new DuplicateWarning(
                                        FILE_DUPLICATE,
                                        "같은 내용의 파일이 이미 붙어 있습니다",
                                        same.stream()
                                                .map(a -> new Duplicate(a.id(), a.originalName(), a.target()))
                                                .toList()))));
            }
        }

        UUID id = attachments.newId();
        LocalDate today = LocalDate.now(clock);
        String key = "%s/%d/%02d/%s.%s"
                .formatted(
                        command.targetType().folder(),
                        today.getYear(),
                        today.getMonthValue(),
                        id,
                        format.storedExtension());
        storage.store(key, content);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    storage.discard(key);
                }
            }
        });
        attachments.insert(new NewAttachment(
                id,
                command.targetType(),
                command.targetId(),
                command.originalName(),
                format.contentType(),
                key,
                hash,
                content.length,
                command.note(),
                actorId));
        return queries.findById(id).orElseThrow();
    }

    /**
     * 첨부 파일 내용(열기·내려받기). 떼어 냈거나 대상 문서가 없거나 삭제됐으면 404. 디스크에 파일이 없으면 감사 권한자에게 알리고({@code ATTACHMENT_MISSING})
     * 500 {@code INTERNAL_ERROR}. 알림을 남기려고 트랜잭션 없이 읽는다(실패해도 알림은 저장된다).
     *
     * @param canViewCost 금액 보기 권한이 있는지. 없으면 자기가 올린 첨부만 연다(INV-86), 남의 것은 403
     */
    public OpenedAttachment open(UUID id, UUID viewerId, boolean canViewCost) {
        StoredAttachment stored = queries.findStored(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        AttachmentView view = stored.view();
        if (!canViewCost && !view.uploadedBy().id().equals(viewerId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        requireTarget(view.target().type(), view.target().id(), false);
        return storage.open(stored.storageKey())
                .map(resource -> new OpenedAttachment(view, resource))
                .orElseThrow(() -> {
                    log.error("첨부 파일이 디스크에 없습니다: attachment={}, storageKey={}", id, stored.storageKey());
                    notifications.attachmentMissing(
                            auditors.auditorIds(),
                            view.target().id(),
                            "%s에 붙은 \"%s\" 파일을 찾을 수 없습니다. 백업에서 복구해 주세요"
                                    .formatted(view.target().label(), view.originalName()));
                    return new BusinessException(ErrorCode.INTERNAL_ERROR);
                });
    }

    /**
     * 첨부를 뗀다(#104). 소프트 삭제이고 되돌리지 않는다. 디스크 파일은 지우지 않는다(영구 보관). 문서 상태·월 마감과 상관없다. 없거나 이미 뗐거나 대상 문서가
     * 없거나 삭제됐으면 404(문서 행을 공유 잠금해 떼는 동안 삭제와 겹치지 않게 한다).
     */
    @Transactional
    public void detach(UUID id, UUID actorId) {
        AttachmentView view = queries.findStored(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND))
                .view();
        requireTarget(view.target().type(), view.target().id(), true);
        if (!attachments.detach(id, actorId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
    }

    /** 열기 결과. {@code content}는 디스크 파일을 스트림으로 내준다. */
    public record OpenedAttachment(AttachmentView view, Resource content) {}

    private void requireTarget(AttachmentTargetType targetType, UUID targetId, boolean lock) {
        boolean exists = switch (targetType) {
            case TRADE_DOCUMENT ->
                lock
                        ? projects.lockDocument(targetId).isPresent()
                        : projects.findDocument(targetId).isPresent();
        };
        if (!exists) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** {@code details.warnings[]}의 같은 내용 경고. {@code attachments}는 그 내용이 붙은 첨부와 대상 문서. */
    record DuplicateWarning(String code, String message, List<Duplicate> attachments) {}

    record Duplicate(UUID id, String originalName, AttachmentView.AttachmentTarget target) {}
}
