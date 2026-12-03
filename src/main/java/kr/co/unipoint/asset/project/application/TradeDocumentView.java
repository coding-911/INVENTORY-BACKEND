package kr.co.unipoint.asset.project.application;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.project.application.Refs.PartnerRef;
import kr.co.unipoint.asset.project.application.Refs.ProjectRef;
import kr.co.unipoint.asset.project.application.Refs.UserRef;
import kr.co.unipoint.asset.project.domain.TradeDocumentStatus;
import kr.co.unipoint.asset.project.domain.TradeType;

/**
 * 거래 문서 하나 (응답 객체 {@code TradeDocument}, API 명세서 3절).
 *
 * @param lines 상세 조회에서만 채운다(줄 번호 순). 목록에서는 null
 * @param updatedAt 고친 적이 없으면 null
 * @param deletedAt 삭제된 문서만
 * @param deletedBy 삭제된 문서만
 */
public record TradeDocumentView(
        UUID id,
        ProjectRef project,
        TradeType tradeType,
        PartnerRef partner,
        String documentNo,
        LocalDate documentDate,
        TradeDocumentStatus status,
        String note,
        List<TradeLineView> lines,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        OffsetDateTime deletedAt,
        UserRef deletedBy,
        int version) {

    public TradeDocumentView withLines(List<TradeLineView> value) {
        return new TradeDocumentView(
                id,
                project,
                tradeType,
                partner,
                documentNo,
                documentDate,
                status,
                note,
                value,
                createdAt,
                updatedAt,
                deletedAt,
                deletedBy,
                version);
    }
}
