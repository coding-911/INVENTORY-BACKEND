package kr.co.unipoint.asset.equipment.domain;

import java.time.LocalDate;
import java.util.UUID;

/** 보증 기록 저장소. 구현은 {@code infrastructure/persistence}. */
public interface Warranties {

    /**
     * 원래 장비의 보증을 새 장비로 승계한다(재고 원장 처리 규칙 5.5): 상태·시작일·만료일·시작 기준을 그대로 옮기고 {@code inherited_from_equipment_id}에
     * 원래 장비를 남긴다. 원래 장비에 보증 기록이 없으면 아무것도 하지 않는다.
     */
    void inherit(UUID fromEquipmentId, UUID toEquipmentId, UUID actorId);

    /**
     * 교체해 주기에서 담당자가 보증 기간을 정했다(재고 원장 처리 규칙 5.5). 새 장비의 보증을 확인됨·직접 입력({@code MANUAL})으로 만들고 {@code
     * inherited_from_equipment_id}에 원래 장비를 남기며, 승계했을 기간(원래 장비의 보증, 없으면 비움)에서 바꾼 것을 보증 변경 이력에 남긴다.
     */
    void inheritWithDates(
            UUID fromEquipmentId,
            UUID toEquipmentId,
            LocalDate startDate,
            LocalDate endDate,
            String reason,
            UUID actorId);

    /** 교체해 주기 취소: 새 장비가 원래 장비에서 승계한 보증과 그 변경 이력을 지운다. */
    void removeInherited(UUID fromEquipmentId, UUID toEquipmentId);
}
