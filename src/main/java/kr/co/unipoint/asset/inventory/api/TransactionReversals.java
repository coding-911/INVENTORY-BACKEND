package kr.co.unipoint.asset.inventory.api;

import java.util.List;
import java.util.UUID;

/**
 * 처리 취소가 처리의 출처(업무 기록)에 하는 일 (재고 원장 처리 규칙 10절 "취소에 따른 연쇄 복원"). 원장은 inventory가 쓰고 출처는 위 모듈이 가지므로
 * inventory가 이 인터페이스를 부르고 위 모듈이 구현한다(docs/dev/directory-structure.md 5절 규칙 7). 구현마다 자기 출처가 아니면 아무것도 하지 않는다.
 *
 * <p>모두 호출하는 쪽 트랜잭션 안에서 부른다. 막히면 예외를 던지고 취소 전체가 저장되지 않는다.
 */
public interface TransactionReversals {

    /** 현재 재고 행을 잠그기 전에 부른다. 출처 행을 잠근다(출처 처리와 같은 잠금 순서: 출처 → 재고). */
    void lock(Reversal reversal);

    /** 취소 원장 줄을 저장한 뒤 부른다. 출처의 처리 수량·상태를 되돌린다. */
    void reversed(Reversal reversal, UUID actorId);

    /**
     * @param transactionType 원래 묶음의 처리 유형(예: {@code RECEIPT}, {@code ISSUE})
     * @param sourceType 원래 묶음의 출처 유형. 없으면 null
     * @param sourceId 원래 묶음의 출처. 없으면 null
     * @param reasonCode 원래 묶음의 사유 코드(예: 공급사 반품의 {@code REFUND}). 없으면 null
     * @param whole 원래 묶음의 줄을 모두 취소했으면 true
     * @param lines 취소한 줄 중 거래 품목에 연결된 것. 거래 품목마다 하나로 합친다
     * @param loanLines 취소한 줄 중 대차 품목에 연결된 것(차입 받기·대여 출고·대차에 연결한 초기 재고). 대차 품목마다 하나로 합친다
     */
    record Reversal(
            UUID transactionId,
            String transactionType,
            String sourceType,
            UUID sourceId,
            String reasonCode,
            boolean whole,
            List<ReversedTradeLine> lines,
            List<ReversedLoanLine> loanLines) {}

    /** @param quantity 원래 처리가 거래 품목에 더한 수량(양수). 오류 조정만 줄인 것이면 음수 */
    record ReversedTradeLine(UUID tradeLineId, int quantity) {}

    /** @param quantity 원래 처리가 대차 품목의 받은·내보낸 수량에 더한 수량(양수). 짝 줄은 들어온 쪽만 센다 */
    record ReversedLoanLine(UUID loanLineId, int quantity) {}
}
