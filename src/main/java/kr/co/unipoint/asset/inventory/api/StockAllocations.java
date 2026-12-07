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

    /** 제품마다 활성 보유 배정의 남은 수량 합(소유 무관). 재고 목록의 배정 수량. 배정이 없는 제품은 결과에 없다. */
    Map<UUID, Long> allocatedByProduct(Collection<UUID> productIds);

    /**
     * 창고 출고에서 재고 행을 잠그기 전에 부른다. 그 프로젝트의 활성 보유 배정을 먼저 소진한다: 고른 장비의 장비 배정 → 같은 제품·소유의 수량 배정(먼저 만든 것부터).
     * 고른 장비가 다른 대상에 배정돼 있으면 400 {@code ALLOCATED_TO_OTHER_PROJECT}.
     */
    void consumeForIssue(UUID projectId, List<IssuedStock> lines, UUID actorId);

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

    /** @param equipmentIds 시리얼 제품이면 내보내는 장비. 아니면 비운다 */
    record IssuedStock(OwnedProduct owned, int quantity, List<UUID> equipmentIds) {

        public IssuedStock {
            equipmentIds = List.copyOf(equipmentIds);
        }
    }
}
