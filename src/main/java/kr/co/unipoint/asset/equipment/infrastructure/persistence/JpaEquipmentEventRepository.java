package kr.co.unipoint.asset.equipment.infrastructure.persistence;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.equipment.domain.EquipmentEvent;
import kr.co.unipoint.asset.equipment.domain.EquipmentEventRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/** {@link EquipmentEventRepository}의 Spring Data 구현. */
interface JpaEquipmentEventRepository extends JpaRepository<EquipmentEvent, UUID>, EquipmentEventRepository {

    @Override
    @Query("SELECT count(e) > 0 FROM EquipmentEvent e WHERE e.equipmentId = :equipmentId"
            + " AND e.toStatus = kr.co.unipoint.asset.equipment.domain.EquipmentStatus.DELIVERED")
    boolean everDelivered(UUID equipmentId);

    @Override
    @Query("SELECT DISTINCT e.equipmentId FROM EquipmentEvent e WHERE e.equipmentId IN :equipmentIds")
    Set<UUID> equipmentWithEvents(Collection<UUID> equipmentIds);
}
