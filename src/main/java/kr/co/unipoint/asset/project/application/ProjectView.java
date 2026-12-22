package kr.co.unipoint.asset.project.application;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.project.application.Refs.PartnerRef;
import kr.co.unipoint.asset.project.domain.ProjectStatus;
import kr.co.unipoint.asset.project.domain.TradeDocumentStatus;
import kr.co.unipoint.asset.project.domain.TradeType;

/**
 * 프로젝트 하나 (응답 객체 {@code Project}, API 명세서 3절).
 *
 * @param customer 고객사. 없으면 null
 * @param stock 스탁 상시 프로젝트인지
 * @param documents 상세 조회에서만 채운다(삭제되지 않은 문서 중 문서일 최신 {@link #RECENT_DOCUMENTS}건). 목록에서는 null
 * @param documentCount 삭제되지 않은 문서 전체 수. 상세 조회에서만 채운다
 * @param updatedAt 고친 적이 없으면 null
 */
public record ProjectView(
        UUID id,
        String projectCode,
        String projectName,
        PartnerRef customer,
        ProjectStatus status,
        boolean stock,
        String note,
        List<DocumentSummary> documents,
        Integer documentCount,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        int version) {

    /** 상세에 보이는 문서 수. 나머지는 거래 문서 목록에서 찾는다(스탁 프로젝트는 문서가 계속 쌓인다). */
    public static final int RECENT_DOCUMENTS = 20;

    public ProjectView withDocuments(List<DocumentSummary> recent, int count) {
        return new ProjectView(
                id,
                projectCode,
                projectName,
                customer,
                status,
                stock,
                note,
                recent,
                count,
                createdAt,
                updatedAt,
                version);
    }

    /** 프로젝트 상세의 문서 한 줄. */
    public record DocumentSummary(
            UUID id,
            TradeType tradeType,
            PartnerRef partner,
            String documentNo,
            LocalDate documentDate,
            TradeDocumentStatus status) {}
}
