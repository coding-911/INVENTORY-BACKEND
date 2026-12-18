package kr.co.unipoint.asset.equipment.web.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.equipment.application.EquipmentView.LocationRef;
import kr.co.unipoint.asset.equipment.application.EquipmentView.PartnerRef;
import kr.co.unipoint.asset.equipment.application.EquipmentView.ProductRef;
import kr.co.unipoint.asset.equipment.application.EquipmentView.ProjectRef;
import kr.co.unipoint.asset.equipment.application.EquipmentView.WarrantySummary;
import kr.co.unipoint.asset.equipment.domain.EquipmentStatus;
import kr.co.unipoint.asset.equipment.domain.OriginType;
import kr.co.unipoint.asset.equipment.domain.SerialStatus;
import kr.co.unipoint.asset.inventory.api.OwnerType;

/**
 * 응답 객체 {@code Equipment} (API 명세서 3절).
 *
 * @param serialNo 미확인이면 null
 * @param currentLocation 납품 완료 등 재고 자리에 없으면 null
 * @param replacedByEquipmentId 이 장비를 바꾼 새 장비(교체·다른 시리얼 수리). 보증은 그 장비가 이어받았다
 * @param replacedBySerialNo 그 새 장비의 시리얼. 바꾼 장비가 없거나 시리얼 미확인이면 null
 * @param replacesEquipmentId 이 장비가 바꾼 옛 장비
 * @param warranty 보증 기록이 없으면 null
 * @param events 상세에만 넣는다(날짜순). 목록에는 없다
 */
public record EquipmentResponse(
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
        @JsonInclude(JsonInclude.Include.NON_NULL) List<EquipmentEventResponse> events) {}
