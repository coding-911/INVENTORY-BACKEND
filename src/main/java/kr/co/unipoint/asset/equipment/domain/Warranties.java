package kr.co.unipoint.asset.equipment.domain;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 보증 기록 저장소. 구현은 {@code infrastructure/persistence}. */
public interface Warranties {

    /** 새 장비에 원래 있던 보증을 승계로 바꿀 때 변경 이력 사유의 머리. 교체 취소가 이 기록으로 이전 날짜를 되돌린다. */
    String INHERIT_REASON = "교체 승계";

    /** 교체로 보증을 넘긴 장비를 다시 고객에게 내보낼 때 변경 이력 사유. 한 번만 끊도록 이 기록을 본다. */
    String REDELIVER_REASON = "다시 납품: 교체로 넘긴 보증을 끊음";

    /**
     * 원래 장비의 보증을 새 장비로 승계한다(재고 원장 처리 규칙 5.5): 상태·시작일·만료일·시작 기준을 그대로 옮기고 {@code inherited_from_equipment_id}에
     * 원래 장비를 남긴다. 원래 장비에 보증 기록이 없으면 미확인으로 시작한다(#75). 새 장비에 이미 보증이 있으면(재고에 있을 때 넣은 것) 승계한 값으로
     * 바꾸고 이전 날짜를 보증 변경 이력에 남긴다({@link #INHERIT_REASON}로 시작하는 사유).
     */
    void inherit(UUID fromEquipmentId, UUID toEquipmentId, UUID actorId);

    /**
     * 교체해 주기에서 담당자가 보증 기간을 정했다(재고 원장 처리 규칙 5.5). 새 장비의 보증을 확인됨·직접 입력({@code MANUAL})으로 만들고 {@code
     * inherited_from_equipment_id}에 원래 장비를 남기며, 승계했을 기간(원래 장비의 보증, 없으면 비움)에서 바꾼 것을 보증 변경 이력에 남긴다. 새 장비에
     * 이미 보증이 있으면 그 보증을 바꾸고 이전 날짜를 이력에 남긴다(사유는 {@link #INHERIT_REASON}로 시작).
     */
    void inheritWithDates(
            UUID fromEquipmentId,
            UUID toEquipmentId,
            LocalDate startDate,
            LocalDate endDate,
            String reason,
            UUID actorId);

    /**
     * 교체해 주기 취소: 새 장비가 원래 장비에서 승계한 보증과 그 변경 이력을 지운다. 새 장비에 원래 있던 보증을 바꿨으면 지우지 않고 그 날짜로 되돌리며
     * 되돌린 것을 이력에 남긴다(시작 기준은 바꾼 채로 둔다).
     */
    void removeInherited(UUID fromEquipmentId, UUID toEquipmentId, UUID actorId);

    /**
     * 교체로 보증을 다른 장비에 넘긴 장비를 다시 고객에게 내보낸다(납품·임시 설치). 넘긴 보증은 이 장비의 것이 아니므로 날짜·시작 기준을 비워 미확인으로
     * 두고({@link #REDELIVER_REASON}로 이력에 남김) 새 보증은 사람이 넣는다. 한 번 끊은 장비는 다시 끊지 않는다(그 뒤에 넣은 보증을 지우지 않는다). 보증
     * 행이 없으면 미확인 행을 만들어 끊은 것을 남긴다.
     */
    void detachPassedOn(UUID equipmentId, UUID actorId);

    /** 장비의 보증 행을 잠근다(FOR UPDATE). 없으면 빈 값. 부르는 쪽이 장비 행을 먼저 잠가 같은 장비의 첫 넣기가 겹치지 않게 한다. */
    Optional<WarrantyRecord> findForUpdate(UUID equipmentId);

    /** 보증 행을 만든다. 만든 행의 id. */
    UUID insert(
            UUID equipmentId,
            String status,
            LocalDate startDate,
            LocalDate endDate,
            String basis,
            String note,
            UUID actorId);

    /** 보증 행의 날짜·기준·비고를 바꾸고 version을 올린다. */
    void update(
            UUID warrantyId,
            String status,
            LocalDate startDate,
            LocalDate endDate,
            String basis,
            String note,
            UUID actorId);

    /** 보증 날짜를 바꾼 기록(#75, INV-69). */
    void recordChange(
            UUID warrantyId,
            LocalDate oldStartDate,
            LocalDate oldEndDate,
            LocalDate newStartDate,
            LocalDate newEndDate,
            String reason,
            UUID actorId);

    /**
     * 납품 완료·임시 설치 장비의 보증 중 만료일이 {@code from}~{@code to}이고 그 만료일로 아직 알리지 않은 것을 잠근다. 다른 작업이 잠근 행은 건너뛴다(SKIP
     * LOCKED). 만료일·제품·시리얼 순.
     */
    List<ExpiringWarranty> lockExpiring(LocalDate from, LocalDate to);

    /** 지금 만료일로 알렸다고 남긴다. 만료일이 바뀌면 다시 알린다. */
    void markNotified(Collection<UUID> warrantyIds);
}
