package kr.co.unipoint.asset.equipment.domain;

import java.util.UUID;

/** 보증 기록 저장소. 구현은 {@code infrastructure/persistence}. */
public interface Warranties {

    /**
     * 원래 장비의 보증을 새 장비로 승계한다(재고 원장 처리 규칙 5.5): 상태·시작일·만료일·시작 기준을 그대로 옮기고 {@code inherited_from_equipment_id}에
     * 원래 장비를 남긴다. 원래 장비에 보증 기록이 없으면 아무것도 하지 않는다.
     */
    void inherit(UUID fromEquipmentId, UUID toEquipmentId, UUID actorId);
}
