package kr.co.unipoint.asset.loan.web.response;

import com.fasterxml.jackson.annotation.JsonInclude;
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
 * 응답 객체 {@code LoanDocument} (API 명세서 3절). 대차 수수료는 4단계에 더한다.
 *
 * @param project 관련 프로젝트(참고용). 없으면 null
 * @param overdueDays 진행 중이고 기한이 지났으면 지난 날 수, 아니면 null
 * @param approval 대여 승인. 차입·기준일 전 대차는 null
 * @param lines 줄 번호 순
 * @param changes 상세·수정 등 문서 하나를 돌려주는 응답에만(오래된 것부터)
 * @param settlements 정산 기록. 상세 응답에만(오래된 것부터, 취소 포함)
 * @param convertedTradeDocument ② 전환 정산의 거래 문서. 없으면 null
 * @param deletedAt 삭제된 문서만
 * @param deletedBy 삭제된 문서만
 * @param reviewRequestId 승인·확인 요청을 만든 응답에만
 * @param reviews 대여 승인·동급 모델 정산 승인·기한 변경 확인 요청(종류마다 가장 최근 것, 최근 것부터). 문서 하나를 돌려주는 응답에만
 */
public record LoanDocumentResponse(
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
        List<LoanLineResponse> lines,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<LoanChangeResponse> changes,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<LoanSettlementResponse> settlements,
        ConvertedDocumentRef convertedTradeDocument,
        OffsetDateTime createdAt,
        UserRef createdBy,
        OffsetDateTime updatedAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) OffsetDateTime deletedAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) UserRef deletedBy,
        int version,
        @JsonInclude(JsonInclude.Include.NON_NULL) UUID reviewRequestId,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<ReviewSummary> reviews) {

    /**
     * 대여 승인.
     *
     * @param status REQUIRED(요청 전)·PENDING·APPROVED·REJECTED
     */
    public record Approval(LoanApprovalStatus status, UserRef approvedBy, OffsetDateTime approvedAt) {}
}
