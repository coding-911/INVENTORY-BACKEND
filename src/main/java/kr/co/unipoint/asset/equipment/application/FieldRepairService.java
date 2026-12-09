package kr.co.unipoint.asset.equipment.application;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.equipment.domain.Equipment;
import kr.co.unipoint.asset.equipment.domain.EquipmentEvent;
import kr.co.unipoint.asset.equipment.domain.EquipmentEventRepository;
import kr.co.unipoint.asset.equipment.domain.EquipmentRepository;
import kr.co.unipoint.asset.equipment.domain.EquipmentStatus;
import kr.co.unipoint.asset.inventory.api.BusinessDates;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 현장 수리 기록 (API 목록 "현장 수리 기록", 재고 원장 처리 규칙 5.7). 고객 현장에서 고치고 끝난 수리는 재고가 움직이지 않으므로 원장을 쓰지 않고 장비 이력
 * {@code FIELD_REPAIR}만 남긴다. 상태·위치·마지막 처리일은 그대로다(처리 이력에 나오지 않고 뒤 처리의 날짜 순서를 막지 않는다).
 */
@Service
public class FieldRepairService {

    private final EquipmentRepository equipment;
    private final EquipmentEventRepository events;
    private final EquipmentQueries queries;
    private final BusinessDates dates;

    FieldRepairService(
            EquipmentRepository equipment,
            EquipmentEventRepository events,
            EquipmentQueries queries,
            BusinessDates dates) {
        this.equipment = equipment;
        this.events = events;
        this.queries = queries;
        this.dates = dates;
    }

    /**
     * 검사 순서: 장비(없음 404) → 업무 날짜(미래·7일 지남·마감된 달, API 명세서 1.10) → 상태(납품 완료·임시 설치가 아니면 {@code
     * EQUIPMENT_STATE_INVALID}) → 날짜 순서(마지막 처리일보다 앞이면 {@code EQUIPMENT_DATE_ORDER}).
     *
     * @param canCorrectRecords {@code RECORD_CORRECT}가 있으면 7일 지난 날짜도 된다
     * @return 남긴 이력
     */
    @Transactional
    public EquipmentEventView record(
            UUID equipmentId, LocalDate businessDate, String note, boolean canCorrectRecords, UUID actorId) {
        Equipment target =
                equipment.findForUpdate(equipmentId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        dates.checkPosting(businessDate, canCorrectRecords);
        if (target.status() != EquipmentStatus.DELIVERED && target.status() != EquipmentStatus.TEMP_INSTALLED) {
            throw new BusinessException(
                    ErrorCode.EQUIPMENT_STATE_INVALID, null, null, Map.of("equipmentIds", List.of(equipmentId)));
        }
        if (businessDate.isBefore(target.lastEventDate())) {
            throw new BusinessException(
                    ErrorCode.EQUIPMENT_DATE_ORDER, null, "INV-22", Map.of("equipmentIds", List.of(equipmentId)));
        }
        EquipmentEvent saved = events.saveAllAndFlush(
                        List.of(EquipmentEvent.fieldRepair(equipmentId, businessDate, note.strip(), actorId)))
                .getFirst();
        return queries.findEvents(equipmentId).stream()
                .filter(e -> e.id().equals(saved.id()))
                .findFirst()
                .orElseThrow();
    }
}
