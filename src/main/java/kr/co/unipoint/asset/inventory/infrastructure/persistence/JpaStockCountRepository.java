package kr.co.unipoint.asset.inventory.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.domain.StockCount;
import kr.co.unipoint.asset.inventory.domain.StockCountRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/** {@link StockCountRepository}의 Spring Data 구현. */
interface JpaStockCountRepository extends JpaRepository<StockCount, UUID>, StockCountRepository {

    @Override
    @Query(value = "SELECT nextval('inventory.sq_stock_counts_no')", nativeQuery = true)
    long nextNumber();

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM StockCount c WHERE c.id = :id")
    Optional<StockCount> findForUpdate(UUID id);
}
