package kr.co.unipoint.asset.inventory.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.domain.StockTransaction;
import kr.co.unipoint.asset.inventory.domain.StockTransactionRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/** {@link StockTransactionRepository}의 Spring Data 구현. */
interface JpaStockTransactionRepository extends JpaRepository<StockTransaction, UUID>, StockTransactionRepository {

    @Override
    @Query(value = "SELECT nextval('inventory.sq_stock_transactions_no')", nativeQuery = true)
    long nextNumber();

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM StockTransaction t WHERE t.id = :id")
    Optional<StockTransaction> findForUpdate(UUID id);
}
