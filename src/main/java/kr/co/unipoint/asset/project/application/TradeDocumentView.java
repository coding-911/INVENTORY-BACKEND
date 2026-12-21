package kr.co.unipoint.asset.project.application;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.project.application.Refs.PartnerRef;
import kr.co.unipoint.asset.project.application.Refs.ProjectRef;
import kr.co.unipoint.asset.project.application.Refs.TradeDocumentRef;
import kr.co.unipoint.asset.project.application.Refs.UserRef;
import kr.co.unipoint.asset.project.domain.TradeDocumentStatus;
import kr.co.unipoint.asset.project.domain.TradeType;

/**
 * 거래 문서 하나 (응답 객체 {@code TradeDocument}, API 명세서 3절).
 *
 * @param lines 상세 조회에서만 채운다(줄 번호 순). 목록에서는 null
 * @param updatedAt 고친 적이 없으면 null
 * @param copiedFromDocument 매입·선발주를 복사한 매출 문서만(PRJ-04)
 * @param deletedAt 삭제된 문서만
 * @param deletedBy 삭제된 문서만
 * @param progress 품목 수량 합과 처리·마감한 수량 합(목록의 "처리 n/m")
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
        TradeDocumentRef copiedFromDocument,
        List<TradeLineView> lines,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        OffsetDateTime deletedAt,
        UserRef deletedBy,
        int version,
        TradeDocumentProgress progress) {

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
                copiedFromDocument,
                value,
                createdAt,
                updatedAt,
                deletedAt,
                deletedBy,
                version,
                progress);
    }

    /**
     * 지우지 않은 품목의 수량 합.
     *
     * @param fulfilledQuantity 처리한 수량 합(기준일 전 처리 포함)
     * @param closedQuantity 잔량 마감한 수량 합
     */
    public record TradeDocumentProgress(int quantity, int fulfilledQuantity, int closedQuantity) {}
}
