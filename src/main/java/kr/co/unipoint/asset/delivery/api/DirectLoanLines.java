package kr.co.unipoint.asset.delivery.api;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 차입 직납이 대차 품목에 하는 일 (INV-40, #89). 빌려 온 물건을 공급사(빌려준 업체)가 고객사 현장으로 바로 보낸 경우다. 대차 문서는 loan이 가지므로 delivery가
 * 이 인터페이스를 부르고 loan이 구현한다(docs/dev/directory-structure.md 5절 규칙 7). 호출하는 쪽 트랜잭션 안에서 부른다.
 */
public interface DirectLoanLines {

    /**
     * 대차 문서를 id 순서로 잠그고 품목마다 보고 받은 수량을 올린다. 오류: 없는 대차 품목 400({@code field} NOT_FOUND), 차입·진행 중이 아님 {@code
     * LOAN_STATE_INVALID}, ③ 원물 반환 방식 {@code LOAN_NO_PERMANENT_DELIVERY}, 매출 품목과 제품이 다름 400({@code field} LOAN_MISMATCH), 남은
     * 수량 초과 {@code LOAN_EXCEEDS_REMAINING}.
     *
     * @return 대차 품목 id → 빌려준 업체(장비 소유)
     */
    Map<UUID, UUID> take(List<LoanTake> takes);

    /**
     * 직납 회차 취소: 받은 수량을 내린다. 그 사이 정산한 수량 아래로는 내릴 수 없다({@code REVERSAL_NOT_ALLOWED}, {@code reason} {@code
     * LOAN_SETTLED}).
     *
     * @param quantities 대차 품목 id → 되돌릴 수량
     */
    void giveBack(Map<UUID, Integer> quantities);

    /**
     * @param field 오류에 쓸 요청 필드 이름(예: {@code lines[0].loanLineId})
     * @param productId 매출 품목의 제품
     */
    record LoanTake(String field, UUID loanLineId, UUID productId, int quantity) {}
}
