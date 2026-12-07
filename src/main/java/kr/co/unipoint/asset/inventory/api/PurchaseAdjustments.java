package kr.co.unipoint.asset.inventory.api;

import java.util.List;
import java.util.UUID;

/**
 * 오류 조정이 발주 품목에 하는 일 (재고 원장 처리 규칙 #62, INV-64). 마감된 달의 발주 입고 수량이 틀렸으면 열린 달의 오류 조정에 원래 입고의 발주 품목을 잇고, 그
 * 품목의 처리 수량도 같은 만큼 고친다. 원장은 inventory가 쓰고 발주는 위 모듈이 가지므로 inventory가 부르고 위 모듈(delivery)이 구현한다
 * (docs/dev/directory-structure.md 5절 규칙 7).
 *
 * <p>호출하는 쪽 트랜잭션 안에서, 현재 재고 행을 잠그기 전에 부른다(발주 입고와 같은 잠금 순서: 문서 → 재고). 막히면 예외를 던지고 조정 전체가 저장되지 않는다.
 */
public interface PurchaseAdjustments {

    /**
     * 문서를 잠그고 품목마다 처리 수량을 더하거나 뺀다. 더하는 것은 잔량까지({@code RECEIPT_EXCEEDS_REMAINING}, 넘는 만큼은 발주 외 입고), 빼는 것은 처리 수량까지(400
     * {@code lines[i].quantityDelta}). 완료된 문서에 잔량이 생기면 확정으로 돌린다.
     *
     * @param documentId 원래 입고의 출처(매입·선발주 문서)
     */
    void adjust(UUID documentId, List<AdjustedLine> lines, UUID actorId);

    /**
     * @param index 요청 줄 순서(오류의 필드 이름 {@code lines[i]})
     * @param quantityDelta 0이 아님. 더하면 +, 빼면 −
     */
    record AdjustedLine(int index, UUID tradeLineId, int quantityDelta) {}
}
