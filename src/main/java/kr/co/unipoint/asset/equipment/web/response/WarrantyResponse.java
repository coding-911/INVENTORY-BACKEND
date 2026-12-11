package kr.co.unipoint.asset.equipment.web.response;

import java.time.LocalDate;
import java.util.List;
import kr.co.unipoint.asset.equipment.application.WarrantyView.WarrantyChange;
import kr.co.unipoint.asset.equipment.application.WarrantyView.WarrantyEquipment;
import kr.co.unipoint.asset.equipment.application.WarrantyView.WarrantySource;

/**
 * 응답 객체 {@code Warranty} (API 명세서 3절). 보증 기록이 없는 장비는 미확인으로 보인다.
 *
 * @param status {@code CONFIRMED}(시작일·만료일이 다 있음)·{@code UNKNOWN}
 * @param basis {@code DELIVERY}·{@code MANUFACTURER}·{@code PURCHASE}·{@code MANUAL}. 보증 기록이 없으면 null
 * @param inheritedFrom 교체·다른 시리얼 수리로 이어받았으면 원래 장비
 * @param version 보증 기록이 없으면 null. 넣기·고치기에 그대로 보낸다
 * @param changes 상세에서만, 바꾼 시각이 늦은 것부터. 목록에서는 null
 */
public record WarrantyResponse(
        WarrantyEquipment equipment,
        String status,
        LocalDate startDate,
        LocalDate endDate,
        String basis,
        WarrantySource inheritedFrom,
        String note,
        Integer version,
        List<WarrantyChange> changes) {}
