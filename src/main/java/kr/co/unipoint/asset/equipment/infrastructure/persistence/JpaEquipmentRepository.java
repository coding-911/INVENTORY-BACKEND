package kr.co.unipoint.asset.equipment.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.equipment.domain.Equipment;
import kr.co.unipoint.asset.equipment.domain.EquipmentRepository;
import kr.co.unipoint.asset.equipment.domain.ProductSerial;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/** {@link EquipmentRepository}의 Spring Data 구현. */
interface JpaEquipmentRepository extends JpaRepository<Equipment, UUID>, EquipmentRepository {

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM Equipment e WHERE e.id = :id")
    Optional<Equipment> findForUpdate(UUID id);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM Equipment e WHERE e.id IN :ids ORDER BY e.id")
    List<Equipment> lockAll(Collection<UUID> ids);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM Equipment e WHERE e.replacedByEquipmentId IN :ids ORDER BY e.id")
    List<Equipment> lockReplacedBy(Collection<UUID> ids);

    @Override
    @Query("""
            SELECT new kr.co.unipoint.asset.equipment.domain.ProductSerial(e.productId, e.serialNo)
            FROM Equipment e WHERE e.productId IN :productIds AND e.serialNo IN :serialNos
            AND e.status <> kr.co.unipoint.asset.equipment.domain.EquipmentStatus.RECEIPT_CANCELLED
            """)
    List<ProductSerial> existingSerials(Collection<UUID> productIds, Collection<String> serialNos);
}
