package kr.co.unipoint.asset.allocation.application;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 배정 화면 조회. 구현은 {@code infrastructure/persistence}(JdbcClient). */
public interface AllocationQueries {

    Page<AllocationView> findPage(AllocationFilter filter, Pageable pageable);

    /** 이력 없이. */
    Optional<AllocationView> find(UUID id);

    /** 오래된 것부터. */
    List<AllocationView.Event> findEvents(UUID allocationId);

    /** 제품마다 활성 보유 배정의 남은 수량 합. 배정이 없는 제품은 결과에 없다. */
    Map<UUID, Long> allocatedByProduct(Collection<UUID> productIds);

    /**
     * @param ownerType null이면 모든 소유
     * @param ownerPartnerId 타사 소유를 고를 때 소유 업체. null이면 그 구분의 모든 업체
     */
    AvailableView findAvailable(UUID productId, OwnerType ownerType, UUID ownerPartnerId);
}
