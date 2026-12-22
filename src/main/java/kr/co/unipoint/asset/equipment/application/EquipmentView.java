package kr.co.unipoint.asset.equipment.application;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.equipment.domain.EquipmentStatus;
import kr.co.unipoint.asset.equipment.domain.OriginType;
import kr.co.unipoint.asset.equipment.domain.SerialStatus;
import kr.co.unipoint.asset.inventory.api.OwnerType;

/**
 * 장비 (응답 객체 {@code Equipment}, API 명세서 3절). 참조 record는 응답에서도 그대로 쓴다. OpenAPI 스키마 이름이 클래스 이름이라 다른 모듈의 같은 이름
 * 참조와 필드를 똑같이 둔다.
 *
 * @param serialNo 미확인이면 null
 * @param currentLocation 납품 완료 등 재고 자리에 없으면 null
 * @param replacedByEquipmentId 이 장비를 바꾼 새 장비(교체·다른 시리얼 수리). 보증은 그 장비가 이어받았다
 * @param replacedBySerialNo 그 새 장비의 시리얼. 바꾼 장비가 없거나 시리얼 미확인이면 null
 * @param replacesEquipmentId 이 장비가 바꾼 옛 장비
 * @param warranty 보증 기록이 없으면 null
 * @param events 상세에서만, 날짜순. 목록에서는 null
 */
public record EquipmentView(
        UUID id,
        ProductRef product,
        String serialNo,
        SerialStatus serialStatus,
        EquipmentStatus status,
        LocationRef currentLocation,
        OwnerType ownerType,
        PartnerRef ownerPartner,
        ProjectRef project,
        PartnerRef deliveredPartner,
        UUID replacedByEquipmentId,
        String replacedBySerialNo,
        UUID replacesEquipmentId,
        OriginType originType,
        LocalDate lastEventDate,
        String note,
        WarrantySummary warranty,
        int version,
        List<EquipmentEventView> events) {

    EquipmentView withEvents(List<EquipmentEventView> value) {
        return new EquipmentView(
                id,
                product,
                serialNo,
                serialStatus,
                status,
                currentLocation,
                ownerType,
                ownerPartner,
                project,
                deliveredPartner,
                replacedByEquipmentId,
                replacedBySerialNo,
                replacesEquipmentId,
                originType,
                lastEventDate,
                note,
                warranty,
                version,
                value);
    }

    /** @param unit 제품 단위(예: EA) */
    public record ProductRef(UUID id, String itemCode, String productName, String unit) {}

    /** @param locationType {@code INTERNAL}·{@code REPAIR}·{@code LOAN_OUT}·{@code CUSTOMER_SITE} */
    public record LocationRef(UUID id, String locationCode, String locationName, String locationType) {}

    public record PartnerRef(UUID id, String partnerName) {}

    public record ProjectRef(UUID id, String projectCode, String projectName) {}

    /** @param status {@code CONFIRMED}·{@code UNKNOWN} */
    public record WarrantySummary(String status, LocalDate startDate, LocalDate endDate) {}
}
