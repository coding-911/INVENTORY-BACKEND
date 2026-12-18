package kr.co.unipoint.asset.equipment.application;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.equipment.application.EquipmentView.PartnerRef;
import kr.co.unipoint.asset.equipment.application.EquipmentView.ProductRef;
import kr.co.unipoint.asset.equipment.application.EquipmentView.ProjectRef;

/**
 * 보증 (응답 객체 {@code Warranty}, API 명세서 3절). 보증 행이 없는 장비도 미확인({@code UNKNOWN}) 보증으로 보인다.
 *
 * @param status {@code CONFIRMED}(시작일·만료일이 다 있음)·{@code UNKNOWN}
 * @param basis 시작 기준 {@code DELIVERY}·{@code MANUFACTURER}·{@code PURCHASE}·{@code MANUAL}. 보증 행이 없으면 null
 * @param inheritedFrom 교체·다른 시리얼 수리로 이어받았으면 원래 장비, 아니면 null
 * @param version 보증 행이 없으면 null(넣기·고치기에 그대로 보낸다)
 * @param changes 상세에서만, 바꾼 시각이 늦은 것부터. 목록에서는 null
 */
public record WarrantyView(
        WarrantyEquipment equipment,
        String status,
        LocalDate startDate,
        LocalDate endDate,
        String basis,
        WarrantySource inheritedFrom,
        String note,
        Integer version,
        List<WarrantyChange> changes) {

    public WarrantyView withChanges(List<WarrantyChange> changes) {
        return new WarrantyView(
                equipment, status, startDate, endDate, basis, inheritedFrom, note, version, List.copyOf(changes));
    }

    /**
     * @param serialNo 미확인 시리얼이면 null
     * @param status 장비 상태
     * @param replacedByEquipmentId 이 장비를 바꾼 새 장비(교체·다른 시리얼 수리, 보증을 이어받음). 장비 응답과 같은 뜻
     * @param replacedBySerialNo 그 새 장비의 시리얼. 바꾼 장비가 없거나 시리얼 미확인이면 null
     */
    public record WarrantyEquipment(
            UUID id,
            String serialNo,
            ProductRef product,
            String status,
            PartnerRef deliveredPartner,
            ProjectRef project,
            UUID replacedByEquipmentId,
            String replacedBySerialNo) {}

    public record WarrantySource(UUID equipmentId, String serialNo) {}

    /** 보증 날짜를 바꾼 기록. 처음 채울 때는 이전 날짜가 비어 있고 사유가 없을 수 있다. 바꾼 시각은 Asia/Seoul. */
    public record WarrantyChange(
            LocalDate oldStartDate,
            LocalDate oldEndDate,
            LocalDate newStartDate,
            LocalDate newEndDate,
            String reason,
            UserRef changedBy,
            OffsetDateTime changedAt) {}

    public record UserRef(UUID id, String name) {}
}
