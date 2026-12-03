package kr.co.unipoint.asset.warehouse.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.warehouse.domain.Warehouse;
import kr.co.unipoint.asset.warehouse.domain.WarehouseRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/** {@link WarehouseRepository}의 Spring Data 구현. 삭제된 행까지 보는 검사는 SQL로 쓴다({@code @SQLRestriction}을 피함). */
interface JpaWarehouseRepository extends JpaRepository<Warehouse, UUID>, WarehouseRepository {

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT w FROM Warehouse w WHERE w.id = :id")
    Optional<Warehouse> findForUpdate(UUID id);

    @Override
    @Query(
            value = "SELECT is_active FROM warehouse.warehouses WHERE id = :id AND deleted_at IS NULL FOR SHARE",
            nativeQuery = true)
    Optional<Boolean> lockActiveForLocation(UUID id);

    @Override
    @Query(
            value = "SELECT EXISTS (SELECT 1 FROM warehouse.warehouses WHERE warehouse_code = :warehouseCode)",
            nativeQuery = true)
    boolean existsByCode(String warehouseCode);

    @Override
    @Query(
            value = "SELECT EXISTS (SELECT 1 FROM warehouse.locations WHERE warehouse_id = :id AND deleted_at IS NULL)",
            nativeQuery = true)
    boolean hasLocation(UUID id);
}
