package kr.co.unipoint.asset.equipment.domain;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** 장비 이력 저장소. 구현은 {@code infrastructure/persistence}. */
public interface EquipmentEventRepository {

    <S extends EquipmentEvent> List<S> saveAllAndFlush(Iterable<S> events);

    /** 고객에게 납품한 적이 있는지(납품 완료 상태가 된 이력이 있는지). 있으면 시리얼을 고치는 데 {@code RECORD_CORRECT}가 필요하다(INV-61). */
    boolean everDelivered(UUID equipmentId);

    /** 이력이 하나라도 있는 장비. */
    Set<UUID> equipmentWithEvents(Collection<UUID> equipmentIds);
}
