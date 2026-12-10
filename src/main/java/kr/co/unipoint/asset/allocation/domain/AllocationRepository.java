package kr.co.unipoint.asset.allocation.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.OwnedProduct;

/** 배정 저장소. 구현은 {@code infrastructure/persistence}. 여러 행을 잠글 때는 id 순서로 잠근다. */
public interface AllocationRepository {

    /** 행을 잠근다(PESSIMISTIC_WRITE). */
    Optional<Allocation> findForUpdate(UUID id);

    /** 그 제품·소유의 활성 보유 배정(장비 배정 포함). 잠그지 않는다. 배정 가능 수량과 배정 부족 검사에 쓴다. */
    List<Allocation> findActiveStock(OwnedProduct owned);

    /**
     * 그 장비들의 활성 배정. 잠그지 않는다. 원장 쓰기가 재고 행을 잠근 채 부르므로 배정 행을 잠그면 배정 → 재고 순서로 잠그는 처리와 서로 기다릴 수 있다. 장비 배정은
     * 그 재고 행을 먼저 잠그고 만들므로 잠그지 않아도 겹치지 않는다.
     */
    List<Allocation> findActiveByEquipment(Collection<UUID> equipmentIds);

    /** 그 장비들의 활성 배정. id 순서로 잠근다. */
    List<Allocation> lockActiveByEquipment(Collection<UUID> equipmentIds);

    /** 그 프로젝트·제품들의 활성 보유 수량 배정(장비 배정 빼고). 먼저 만든 것(id 순서)부터, 잠근다. */
    List<Allocation> lockActiveQuantity(UUID projectId, Collection<UUID> productIds);

    /** {@link #lockActiveQuantity}와 같고 대상이 그 차입 문서의 차입 상환이다. */
    List<Allocation> lockActiveLoanQuantity(UUID loanDocumentId, Collection<UUID> productIds);

    /** 그 발주 품목의 활성 예정 배정. 먼저 만든 것(id 순서)부터, 잠근다. */
    List<Allocation> lockActivePlanned(UUID tradeLineId);

    /** 그 제품들의 활성 검수 대기 배정(자사 소유). id 순서로 잠근다. */
    List<Allocation> lockActiveReceived(Collection<UUID> productIds);

    /** 그 배정들. id 순서로 잠근다. */
    List<Allocation> lockAll(Collection<UUID> ids);

    Allocation save(Allocation allocation);

    Allocation saveAndFlush(Allocation allocation);
}
