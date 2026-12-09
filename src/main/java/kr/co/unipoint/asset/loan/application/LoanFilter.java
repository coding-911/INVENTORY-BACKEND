package kr.co.unipoint.asset.loan.application;

import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.loan.domain.LoanDirection;
import kr.co.unipoint.asset.loan.domain.LoanStatus;
import kr.co.unipoint.asset.loan.domain.SettlementMethod;

/**
 * 대차 문서 목록 조건. null·빈 목록은 조건 없음.
 *
 * @param overdue true면 기한이 지난(기한 다음 날부터) 진행 중 문서만
 * @param loanNo 대차 번호에 들어 있는 글자
 * @param deleted true면 삭제된 문서만(복구 화면), 아니면 삭제되지 않은 문서만
 */
public record LoanFilter(
        LoanDirection direction,
        UUID partnerId,
        UUID projectId,
        List<LoanStatus> statuses,
        SettlementMethod settlementMethod,
        boolean overdue,
        UUID productId,
        String loanNo,
        boolean deleted) {

    public LoanFilter {
        statuses = statuses == null ? List.of() : List.copyOf(statuses);
        loanNo = loanNo == null || loanNo.isBlank() ? null : loanNo.strip();
    }
}
