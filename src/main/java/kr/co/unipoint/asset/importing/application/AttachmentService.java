package kr.co.unipoint.asset.importing.application;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.importing.domain.AttachmentTargetType;
import kr.co.unipoint.asset.importing.domain.Attachments;
import kr.co.unipoint.asset.importing.domain.Attachments.NewAttachment;
import kr.co.unipoint.asset.importing.domain.FileFormat;
import kr.co.unipoint.asset.project.api.ProjectLookup;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 증빙 첨부 (#104, INV-86). 문서 상태·월 마감과 상관없이 붙인다(수량·금액이 아니므로). */
@Service
public class AttachmentService {

    /** 파일당 최대 크기 20MB({@code ck_files_3}). */
    public static final long MAX_BYTES = 20L * 1024 * 1024;

    static final String FILE_DUPLICATE = "FILE_DUPLICATE";

    /** {@code importing.files.original_name} 길이. */
    static final int MAX_NAME_LENGTH = 300;

    private final Attachments attachments;
    private final AttachmentQueries queries;
    private final AttachmentStorage storage;
    private final ProjectLookup projects;
    private final Clock clock;

    AttachmentService(
            Attachments attachments,
            AttachmentQueries queries,
            AttachmentStorage storage,
            ProjectLookup projects,
            Clock clock) {
        this.attachments = attachments;
        this.queries = queries;
        this.storage = storage;
        this.projects = projects;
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
