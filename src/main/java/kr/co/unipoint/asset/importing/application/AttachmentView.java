package kr.co.unipoint.asset.importing.application;

import java.time.Instant;
import java.util.UUID;
import kr.co.unipoint.asset.importing.domain.AttachmentTargetType;

/**
 * 첨부 하나 (API 명세서 3절 {@code Attachment}). 위치 키·해시는 담지 않는다.
 *
 * @param contentType 서버가 판정한 형식
 */
public record AttachmentView(
        UUID id,
        AttachmentTarget target,
        String originalName,
        String contentType,
        long sizeBytes,
        UserRef uploadedBy,
        Instant uploadedAt,
        String note) {

    /** @param label 거래 문서는 "문서번호 · 거래처 · 프로젝트" */
    public record AttachmentTarget(AttachmentTargetType type, UUID id, String label) {}

    public record UserRef(UUID id, String name) {}
}
