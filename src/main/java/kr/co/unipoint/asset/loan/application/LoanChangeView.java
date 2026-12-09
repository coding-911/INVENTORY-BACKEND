package kr.co.unipoint.asset.loan.application;

import java.time.OffsetDateTime;
import kr.co.unipoint.asset.loan.application.Refs.UserRef;

/**
 * 대차 문서 변경 이력 한 건. 값은 화면에 보일 글자다: 상대 업체는 이름, 프로젝트는 "코드 이름", 제품은 "Item Code 제품명"(삭제된 것도 그 이름).
 * 나머지는 저장한 글자 그대로다.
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
