package kr.co.unipoint.asset.importing.web.response;

import java.time.Instant;
import java.util.UUID;
import kr.co.unipoint.asset.importing.domain.AttachmentTargetType;

/**
 * 첨부 (API 명세서 3절 {@code Attachment}). 위치 키·해시는 넣지 않는다.
 *
 * @param contentType {@code application/pdf}·{@code image/jpeg}·{@code image/png}
 * @param canOpen 요청자가 열 수 있는지({@code COST_VIEW}가 있거나 자기가 올린 첨부, INV-86). 화면이 열기 버튼을 숨기는 용도
 */
public record AttachmentResponse(
        UUID id,
        AttachmentTarget target,
        String originalName,
        String contentType,
        long sizeBytes,
        UserRef uploadedBy,
        Instant uploadedAt,
        String note,
        boolean canOpen) {

    /** @param label 거래 문서는 "문서번호 · 거래처 · 프로젝트" */
    public record AttachmentTarget(AttachmentTargetType type, UUID id, String label) {}

    public record UserRef(UUID id, String name) {}
}
