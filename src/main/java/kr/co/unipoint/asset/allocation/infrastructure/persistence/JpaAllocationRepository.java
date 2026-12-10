package kr.co.unipoint.asset.allocation.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.allocation.domain.Allocation;
import kr.co.unipoint.asset.allocation.domain.AllocationRepository;
import kr.co.unipoint.asset.inventory.api.OwnedProduct;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/** {@link AllocationRepository}의 Spring Data 구현. 제품·장비·프로젝트 조건은 {@code ix_allocations_*} 인덱스로 찾는다. */
interface JpaAllocationRepository extends JpaRepository<Allocation, UUID>, AllocationRepository {

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Allocation a WHERE a.id = :id")
    Optional<Allocation> findForUpdate(UUID id);

    @Override
    default List<Allocation> findActiveStock(OwnedProduct owned) {
        return findActiveStock(owned.productId(), owned.ownerType(), owned.ownerPartnerId());
    }

    @Query("""
            SELECT a FROM Allocation a
            WHERE a.productId = :productId AND a.ownerType = :ownerType
              AND a.ownerPartnerId IS NOT DISTINCT FROM :ownerPartnerId
              AND a.status = kr.co.unipoint.asset.allocation.domain.AllocationStatus.ACTIVE
              AND a.sourceType = kr.co.unipoint.asset.allocation.domain.AllocationSource.STOCK
            ORDER BY a.id
            """)
    List<Allocation> findActiveStock(UUID productId, OwnerType ownerType, UUID ownerPartnerId);

    @Override
    @Query("""
            SELECT a FROM Allocation a
            WHERE a.equipmentId IN :equipmentIds
              AND a.status = kr.co.unipoint.asset.allocation.domain.AllocationStatus.ACTIVE
            ORDER BY a.id
            """)
    List<Allocation> findActiveByEquipment(Collection<UUID> equipmentIds);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT a FROM Allocation a
            WHERE a.equipmentId IN :equipmentIds
              AND a.status = kr.co.unipoint.asset.allocation.domain.AllocationStatus.ACTIVE
            ORDER BY a.id
            """)
    List<Allocation> lockActiveByEquipment(Collection<UUID> equipmentIds);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT a FROM Allocation a
            WHERE a.projectId = :projectId AND a.productId IN :productIds AND a.equipmentId IS NULL
              AND a.status = kr.co.unipoint.asset.allocation.domain.AllocationStatus.ACTIVE
              AND a.sourceType = kr.co.unipoint.asset.allocation.domain.AllocationSource.STOCK
            ORDER BY a.id
            """)
    List<Allocation> lockActiveQuantity(UUID projectId, Collection<UUID> productIds);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT a FROM Allocation a
            WHERE a.loanDocumentId = :loanDocumentId AND a.productId IN :productIds AND a.equipmentId IS NULL
              AND a.status = kr.co.unipoint.asset.allocation.domain.AllocationStatus.ACTIVE
              AND a.sourceType = kr.co.unipoint.asset.allocation.domain.AllocationSource.STOCK
            ORDER BY a.id
            """)
    List<Allocation> lockActiveLoanQuantity(UUID loanDocumentId, Collection<UUID> productIds);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT a FROM Allocation a
            WHERE a.sourceTradeLineId = :tradeLineId
              AND a.status = kr.co.unipoint.asset.allocation.domain.AllocationStatus.ACTIVE
              AND a.sourceType = kr.co.unipoint.asset.allocation.domain.AllocationSource.PLANNED
            ORDER BY a.id
            """)
    List<Allocation> lockActivePlanned(UUID tradeLineId);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT a FROM Allocation a
            WHERE a.productId IN :productIds
              AND a.status = kr.co.unipoint.asset.allocation.domain.AllocationStatus.ACTIVE
              AND a.sourceType = kr.co.unipoint.asset.allocation.domain.AllocationSource.RECEIVED
            ORDER BY a.id
            """)
    List<Allocation> lockActiveReceived(Collection<UUID> productIds);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Allocation a WHERE a.id IN :ids ORDER BY a.id")
    List<Allocation> lockAll(Collection<UUID> ids);
}
