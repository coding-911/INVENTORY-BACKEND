package kr.co.unipoint.asset.loan.application;

import java.time.OffsetDateTime;
import kr.co.unipoint.asset.loan.application.Refs.UserRef;

/**
 * 대차 문서 변경 이력 한 건. 값은 저장한 글자 그대로다(제품·거래처·프로젝트는 id).
 *
 * @param lineNo 품목 변경이면 그 줄 번호, 문서 변경이면 null
 * @param field partnerId·projectId·note·dueDate·approvalStatus·productId·quantity·lineNote·lineAdded·lineRemoved·deleted 등
 */
public record LoanChangeView(
        Integer lineNo,
        String field,
        String oldValue,
        String newValue,
        String reason,
        UserRef changedBy,
        OffsetDateTime changedAt) {}
