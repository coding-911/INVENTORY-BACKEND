package kr.co.unipoint.asset.inventory.api;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 보유 배정 확인 인터페이스 (docs/dev/directory-structure.md 5절 규칙 7, INV-35·36). 원장을 쓰는 처리가 부르고 allocation이 구현한다. 구현이 없으면 배정이
 * 없는 것으로 본다. 모두 부르는 쪽 트랜잭션 안에서 부른다.
 */
public interface StockAllocations {

    /**
     * 재고 목록(제품별)의 배정 수량과 배정 가능 수량. 배정 = 활성 보유 배정의 남은 수량 합(소유 무관). 배정 가능 = 배정 가능 수량 조회와 같은 값(자사 창고 정상 재고 −
     * 활성 보유 배정, 소유마다 0 아래로 내려가지 않음). 둘 다 재고 목록 필터와 상관없다. 자사 창고 정상 재고도 배정도 없는 제품은 결과에 없다.
     */
    Map<UUID, ProductAllocation> allocationByProduct(Collection<UUID> productIds);

    /**
     * 창고 출고에서 재고 행을 잠그기 전에 부른다. 그 프로젝트의 활성 보유 배정을 먼저 소진한다: 고른 장비의 장비 배정 → 같은 제품·소유의 수량 배정(먼저 만든 것부터).
     * 고른 장비가 다른 대상에 배정돼 있으면 400 {@code ALLOCATED_TO_OTHER_PROJECT}. 소진 이력은 출고 묶음을 가리킨다(출고 취소가 되돌린다).
     */
    void consumeForIssue(UUID projectId, List<IssuedStock> lines, UUID transactionId, UUID actorId);

    /**
     * 차입 상환 출고(대차 정산)에서 재고 행을 잠그기 전에 부른다. {@link #consumeForIssue}와 같은 순서로 그 차입 문서의 차입 상환 배정을 소진한다. 고른 장비가 다른 대상에
     * 배정돼 있으면 400 {@code ALLOCATED_TO_OTHER_PROJECT}. 처리 취소가 되돌린다.
     */
    void consumeForLoanRepay(UUID loanDocumentId, List<IssuedStock> lines, UUID transactionId, UUID actorId);

    /**
     * 발주 입고와 발주 품목에 이은 늘리는 오류 조정이 원장 줄을 쓰기 전에 부른다(#88). 발주 품목마다 활성 예정 배정을 먼저 만든 것부터 받은 수량만큼 전환한다: 정상 →
     * 보유, 검수 대기 → 검수 대기 배정. 불량·수리 중으로 받은 수량만큼은 남은 예정 배정을 나중에 만든 것부터 풀고 배정한 사람에게 알린다(예정 배정 ≤ 발주 잔량).
     */
    void convertReceipt(UUID transactionId, List<ReceivedStock> lines, UUID actorId);

    /** 검수 판정이 원장 줄을 쓰기 전에 부른다. 제품마다 정상으로 판정한 자사 소유 수량만큼 검수 대기 배정을 먼저 만든 것부터 보유 배정으로 전환한다(#88 ③). */
    void convertInspected(UUID transactionId, Map<UUID, Integer> normalByProduct, UUID actorId);

    /**
     * 자사 창고 검수 대기 재고(자사 소유)를 줄이는 처리가 재고 행을 잠그기 전에 부른다. 그 제품들의 활성 검수 대기 배정을 잠근다(배정 → 재고 잠금 순서, 뒤의 전환·자동
     * 해제가 쓴다).
     */
    void lockReceived(Collection<UUID> productIds);

    /**
     * 자사 창고 검수 대기 재고(자사 소유)가 준 처리가 원장 줄을 쓴 뒤 부른다. 제품마다 바뀐 뒤 수량보다 활성 검수 대기 배정이 많으면 나중에 만든 것부터 모자란 만큼
     * 풀고 배정한 사람에게 알린다(INV-81). 처리를 막지 않는다.
     *
     * @param inspectionAfter 제품 → 바뀐 뒤 자사 창고 검수 대기 재고(자사 소유)
     */
    void releaseUncoveredReceived(Map<UUID, Integer> inspectionAfter, UUID transactionId, UUID actorId);

    /**
     * 처리 취소가 재고 행을 잠그기 전에 부른다. 원래 묶음이 한 전환을 취소하는 수량 안에서 되돌리고(전환 뒤 배정의 남은 수량 → 전환 전 배정), 원래 묶음이 한 소진을
     * 되돌린다(출고 취소, 진행 중인 프로젝트의 해제되지 않은 배정만).
     *
     * @param reversed 취소하는 줄 중 들어왔던(양수) 자사 소유 정상·검수 대기 수량
     */
    void revertForReversal(UUID transactionId, List<ReversedStock> reversed, UUID actorId);

    /**
     * 그 처리 묶음이 소진(출고)·전환(입고·검수)하거나 자동으로 푼(검수 불량·불량 입고·잔량 마감) 배정. 처리 상세에 보인다. 배정·동작마다 처리 취소로 되돌린 만큼을 빼고,
     * 남은 것이 없으면 뺀다. 전환은 전환 뒤 배정 쪽 한 줄. 오래된 것부터.
     */
    List<TransactionAllocation> allocationsOf(UUID transactionId);

    /**
     * 재고 행을 잠그고 수량을 바꾼 뒤 부른다. 자사 창고 정상 재고가 준 제품·소유마다 바뀐 뒤 수량이 활성 보유 배정의 남은 수량 합보다 적으면 400 {@code
     * ALLOCATION_SHORTAGE}(출고면 {@code ALLOCATED_TO_OTHER_PROJECT}), {@code details}에 걸린 배정.
     *
     * @param availableAfter 제품·소유 → 바뀐 뒤 자사 창고 정상 재고
     * @param issuing 창고 출고면 true
     */
    void checkCovered(Map<OwnedProduct, Integer> availableAfter, boolean issuing);

    /** 자사 창고 정상 재고를 떠나는 장비에 활성 배정이 있으면 400 {@code ALLOCATION_SHORTAGE}. 원장 줄을 쓸 때 부른다. */
    void checkEquipmentLeaving(Collection<UUID> equipmentIds);

    /**
     * @param allocated 활성 보유 배정의 남은 수량 합
     * @param allocatable 배정 가능 수량(자사 창고 정상 재고 − 활성 보유 배정, 소유마다 0 아래로 내려가지 않음)
     */
    record ProductAllocation(long allocated, long allocatable) {}

    /** @param condition 정상·검수 대기·불량 */
    record ReceivedStock(UUID tradeLineId, UUID productId, StockCondition condition, int quantity) {}

    /** @param condition 정상(보유 배정 전환을 되돌림)·검수 대기(검수 대기 배정 전환을 되돌림) */
    record ReversedStock(UUID productId, StockCondition condition, int quantity) {}

    /**
     * 처리 묶음이 건드린 배정.
     *
     * @param action {@code CONSUME}·{@code CONVERT}·{@code RELEASE}
     * @param targetType {@code PROJECT}·{@code LOAN_REPAY}
     * @param loanNo 차입 상환 배정만
     * @param fromSourceType 전환만: 전환 전 배정의 출처
     * @param unit 제품 단위(예: EA)
     * @param quantity 되돌린 만큼을 뺀 수량
     */
    record TransactionAllocation(
            UUID id,
            String action,
            String targetType,
            UUID projectId,
            String projectCode,
            String projectName,
            UUID loanDocumentId,
            String loanNo,
            String sourceType,
            String fromSourceType,
            UUID productId,
            String itemCode,
            String productName,
            String unit,
            int quantity) {

        public TransactionAllocation withLoanNo(String value) {
            return new TransactionAllocation(
                    id,
                    action,
                    targetType,
                    projectId,
                    projectCode,
                    projectName,
                    loanDocumentId,
                    value,
                    sourceType,
                    fromSourceType,
                    productId,
                    itemCode,
                    productName,
                    unit,
                    quantity);
        }
    }

    /** @param equipmentIds 시리얼 제품이면 내보내는 장비. 아니면 비운다 */
    record IssuedStock(OwnedProduct owned, int quantity, List<UUID> equipmentIds) {

        public IssuedStock {
            equipmentIds = List.copyOf(equipmentIds);
        }
    }
}
