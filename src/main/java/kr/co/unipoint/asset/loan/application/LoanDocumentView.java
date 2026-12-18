package kr.co.unipoint.asset.loan.application;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.admin.api.ReviewSummary;
import kr.co.unipoint.asset.loan.application.Refs.ConvertedDocumentRef;
import kr.co.unipoint.asset.loan.application.Refs.PartnerRef;
import kr.co.unipoint.asset.loan.application.Refs.ProjectRef;
import kr.co.unipoint.asset.loan.application.Refs.UserRef;
import kr.co.unipoint.asset.loan.domain.LoanApprovalStatus;
import kr.co.unipoint.asset.loan.domain.LoanDirection;
import kr.co.unipoint.asset.loan.domain.LoanStatus;
import kr.co.unipoint.asset.loan.domain.SettlementMethod;

/**
 * 대차 문서 하나 (응답 객체 {@code LoanDocument}, API 명세서 3절).
 *
 * @param project 관련 프로젝트(참고용). 없으면 null
 * @param dueDate 기한. 없으면 null
 * @param overdueDays 진행 중이고 기한이 지났으면 지난 날 수, 아니면 null
 * @param preCutover 기준일 전부터의 대차(승인 없이 초기 재고에 연결)
 * @param approval 대여 승인. 차입·기준일 전 대차는 null
 * @param lines 줄 번호 순
 * @param changes 상세 조회에서만(오래된 것부터). 목록에서는 null
 * @param settlements 상세 조회에서만(오래된 것부터). 목록에서는 null
 * @param convertedTradeDocument ② 전환 정산의 거래 문서. 없으면 null
 * @param deletedAt 삭제된 문서만
 * @param deletedBy 삭제된 문서만
 * @param reviews 대여 승인·동급 모델 정산 승인·기한 변경 확인 요청(종류마다 가장 최근 것). 상세 조회에서만. 목록에서는 null
 */
public record LoanDocumentView(
        UUID id,
        String loanNo,
        LoanDirection direction,
        PartnerRef partner,
        ProjectRef project,
        SettlementMethod settlementMethod,
        LocalDate dueDate,
        Integer overdueDays,
        LoanStatus status,
        boolean preCutover,
        Approval approval,
        String note,
        List<LoanLineView> lines,
        List<LoanChangeView> changes,
        List<LoanSettlementView> settlements,
        ConvertedDocumentRef convertedTradeDocument,
        OffsetDateTime createdAt,
        UserRef createdBy,
        OffsetDateTime updatedAt,
        OffsetDateTime deletedAt,
        UserRef deletedBy,
        int version,
        List<ReviewSummary> reviews) {

    /**
     * @param status REQUIRED(요청 전)·PENDING·APPROVED·REJECTED
     * @param approvedBy 승인했으면
     * @param approvedAt 승인했으면
     */
    public record Approval(LoanApprovalStatus status, UserRef approvedBy, OffsetDateTime approvedAt) {}

    public LoanDocumentView with(List<LoanLineView> lineValues, List<LoanChangeView> changeValues) {
        return with(lineValues, changeValues, null);
    }

    public LoanDocumentView with(
            List<LoanLineView> lineValues,
            List<LoanChangeView> changeValues,
            List<LoanSettlementView> settlementValues) {
        return with(lineValues, changeValues, settlementValues, reviews);
    }

    public LoanDocumentView with(
            List<LoanLineView> lineValues,
            List<LoanChangeView> changeValues,
            List<LoanSettlementView> settlementValues,
            List<ReviewSummary> reviewValues) {
        return new LoanDocumentView(
                id,
                loanNo,
                direction,
                partner,
                project,
                settlementMethod,
                dueDate,
                overdueDays,
                status,
                preCutover,
                approval,
                note,
                lineValues,
                changeValues,
                settlementValues,
                convertedTradeDocument,
                createdAt,
                createdBy,
                updatedAt,
                deletedAt,
                deletedBy,
                version,
                reviewValues);
    }
}
