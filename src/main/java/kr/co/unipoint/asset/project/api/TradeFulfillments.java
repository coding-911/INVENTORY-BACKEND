package kr.co.unipoint.asset.project.api;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 발주 입고·창고 출고·직납이 거래 문서에 하는 일 (재고 원장 처리 규칙 8절, INV-26·27·28). delivery가 부르고 project가 구현한다. 구분·잔량·상태 검사는 부르는 쪽이
 * 하고, 여기서는 잠그고 처리 수량을 올린다. 모두 호출하는 쪽 트랜잭션 안에서 부른다.
 */
public interface TradeFulfillments {

    /** 문서 행을 잠그고(FOR UPDATE) 빼지 않은 품목과 함께 준다. 없거나 삭제됐으면 빈 값. 구분·상태는 부르는 쪽이 본다. */
    Optional<FulfillmentDocument> lock(UUID documentId);

    /** 그 품목의 문서 행을 잠그고 {@link #lock}처럼 준다. 품목이 없거나 빠졌으면 빈 값. 예정 배정이 발주 잔량을 볼 때 쓴다. */
    Optional<FulfillmentDocument> lockByLine(UUID tradeLineId);

    /**
     * 그 품목들의 문서 행을 문서 id 순서로 잠그고(교착 방지) {@link #lock}처럼 준다. 직납처럼 매출·발주 문서를 함께 잠글 때 쓴다. 없거나 빠진 품목은 건너뛴다.
     */
    List<FulfillmentDocument> lockByLines(Collection<UUID> tradeLineIds);

    /**
     * 입고·출고 수량을 품목의 처리 수량에 더하고, 마감 사유가 있으면 남은 잔량을 마감한다. 잔량이 마감된 품목(정정)은 더한 만큼 마감 수량에서 뺀다. 모든 품목의
     * 잔량이 0이 되면 문서를 완료로 바꾼다. 마감한 품목의 예정 배정은 풀린다({@link TradeLineAllocations#releaseForClosedLine}). {@link #lock} 뒤에 부른다.
     *
     * @param transactionId 이 처리 묶음. 풀린 배정이 가리킨다
     */
    void record(UUID documentId, List<LineFulfillment> fulfillments, UUID transactionId, UUID actorId);

    /**
     * 입고·출고 취소로 품목의 처리 수량을 되돌린다. 잔량이 마감된 품목은 되돌린 만큼 마감 수량에 더해 종결을 유지한다. 완료된 문서에 잔량이 생기면 확정으로 돌린다.
     * {@link #lock} 뒤에 부른다.
     *
     * @param fulfillments 품목마다 되돌릴 수량(양수). 마감 사유는 쓰지 않는다
     */
    void revert(UUID documentId, List<LineFulfillment> fulfillments, UUID actorId);

    /**
     * 공급사 반품 환불(재고 원장 처리 규칙 5.3): 품목의 수량과 처리 수량을 함께 줄인다(잔량은 그대로). 문서 변경 이력에 수량 변경을 사유와 함께 남긴다. 수량을
     * 0으로 만들 수는 없다(부르는 쪽이 본다). {@link #lock} 뒤에 부른다.
     *
     * @param refunds 품목마다 환불한 수량(양수). 마감 사유는 쓰지 않는다
     */
    void refund(UUID documentId, List<LineFulfillment> refunds, String reason, UUID actorId);

    /** 환불 취소(공급사 반품 취소): {@link #refund}로 줄인 수량과 처리 수량을 되돌리고 문서 변경 이력에 남긴다. {@link #lock} 뒤에 부른다. */
    void unrefund(UUID documentId, List<LineFulfillment> refunds, String reason, UUID actorId);

    /**
     * @param tradeType {@code PURCHASE}·{@code SALES}·{@code PRE_ORDER}
     * @param status {@code DRAFT}·{@code CONFIRMED}·{@code COMPLETED}·{@code CANCELLED}
     */
    record FulfillmentDocument(
            UUID id, UUID projectId, String tradeType, String status, UUID partnerId, List<FulfillmentLine> lines) {}

    /**
     * @param quantity 품목 수량
     * @param direct 직납 품목
     * @param fulfilled 처리 수량(기준일 이전 처리는 빼고)
     * @param remaining 수량 − 기준일 이전 처리 − 처리 − 마감
     * @param closed 잔량 마감된 품목
     */
    record FulfillmentLine(
            UUID id,
            int lineNo,
            UUID productId,
            int quantity,
            boolean direct,
            int fulfilled,
            int remaining,
            boolean closed) {}

    /** @param closeReason 있으면 이 처리 뒤 남은 잔량을 마감한다 */
    record LineFulfillment(UUID tradeLineId, int quantity, String closeReason) {}
}
