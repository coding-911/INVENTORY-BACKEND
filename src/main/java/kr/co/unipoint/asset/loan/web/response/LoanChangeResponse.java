package kr.co.unipoint.asset.loan.web.response;

import java.time.OffsetDateTime;
import kr.co.unipoint.asset.loan.application.Refs.UserRef;

/**
 * 대차 문서 변경 이력 한 건. 값은 저장한 글자 그대로다(제품·거래처·프로젝트는 id).
 *
 * @param lineNo 품목 변경이면 그 줄 번호
 * @param field partnerId·projectId·note·dueDate·approvalStatus·productId·quantity·lineNote·lineAdded·lineRemoved·deleted
 * @param reason 기한 변경 사유, 반려 사유
 */
public record LoanChangeResponse(
        Integer lineNo,
        String field,
        String oldValue,
        String newValue,
        String reason,
        UserRef changedBy,
        OffsetDateTime changedAt) {}
