package kr.co.unipoint.asset.allocation.application;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockAllocations;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 배정 화면 조회. 구현은 {@code infrastructure/persistence}(JdbcClient). */
public interface AllocationQueries {

    Page<AllocationView> findPage(AllocationFilter filter, Pageable pageable);

    /** 목록 조건(상태 빼고)에 맞는 활성 배정의 남은 수량을 출처마다 합친다. */
    AllocationSummary summary(AllocationFilter filter);

    /** 그 품목들을 출처로 한 활성 배정이 있는지. */
    boolean anyActiveByLine(Collection<UUID> tradeLineIds);

    /** 품목마다 활성 예정 배정의 남은 수량 합. 없는 품목은 결과에 없다. */
    Map<UUID, Integer> plannedByLine(Collection<UUID> tradeLineIds);

    /** 그 프로젝트에 활성 배정이 있는지. */
    boolean anyActiveInProject(UUID projectId);

    /** {@link StockAllocations#allocationsOf}. 대차 번호는 비운다. */
    List<StockAllocations.TransactionAllocation> allocationsOf(UUID transactionId);

    /** 이력 없이. */
    Optional<AllocationView> find(UUID id);

    /** 오래된 것부터. */
    List<AllocationView.Event> findEvents(UUID allocationId);

    /** {@link StockAllocations#allocationByProduct}. */
    Map<UUID, StockAllocations.ProductAllocation> allocationByProduct(Collection<UUID> productIds);

    /**
     * @param ownerType null이면 모든 소유
     * @param ownerPartnerId 타사 소유를 고를 때 소유 업체. null이면 그 구분의 모든 업체
     */
    AvailableView findAvailable(UUID productId, OwnerType ownerType, UUID ownerPartnerId);

    /**
     * 배정할 수 있는 장비: 그 제품의 정상(IN_STOCK)·자사 창고·활성 배정 없는 장비. 위치 코드·시리얼 순.
     *
     * @param serialNo 시리얼에 들어 있는 글자(대소문자 무시). null이면 모두
     */
    Page<AvailableView.Equipment> findAvailableEquipment(
            UUID productId, OwnerType ownerType, UUID ownerPartnerId, String serialNo, Pageable pageable);
}
