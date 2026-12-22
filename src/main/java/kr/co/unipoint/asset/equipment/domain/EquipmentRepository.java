package kr.co.unipoint.asset.equipment.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 장비 저장소. 구현은 {@code infrastructure/persistence}. */
public interface EquipmentRepository {

    <S extends Equipment> List<S> saveAllAndFlush(Iterable<S> equipment);

    /** 행을 잠근다(PESSIMISTIC_WRITE). 없으면 빈 값. */
    Optional<Equipment> findForUpdate(UUID id);

    /** id 순서로 잠근다(PESSIMISTIC_WRITE). 없는 id는 결과에 없다. */
    List<Equipment> lockAll(Collection<UUID> ids);

    /** 이 장비들로 바뀐 장비를 잠근다(replaced_by_equipment_id). id 순서. */
    List<Equipment> lockReplacedBy(Collection<UUID> replacementIds);

    /** 주어진 제품들에 이미 있는(입고 취소 제외), 주어진 시리얼 중 하나인 장비의 (제품, 시리얼). 짝 맞춤은 부르는 쪽이 한다. */
    List<ProductSerial> existingSerials(Collection<UUID> productIds, Collection<String> serialNos);

    boolean existsByOriginType(OriginType originType);
}
