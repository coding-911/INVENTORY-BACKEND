package kr.co.unipoint.asset.equipment.application;

import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.equipment.domain.EquipmentStatus;
import kr.co.unipoint.asset.equipment.domain.OriginType;
import kr.co.unipoint.asset.equipment.domain.SerialStatus;

/**
 * 장비 목록 검색 조건 (API 목록 "장비 목록 (시리얼 찾기)"). 주지 않은 조건은 보지 않는다.
 *
 * @param serialNo 시리얼에 들어 있는 글자(대소문자 무시)
 * @param statuses 하나라도 맞으면
 * @param locationId 현재 위치
 */
public record EquipmentFilter(
        String serialNo,
        UUID productId,
        List<EquipmentStatus> statuses,
        SerialStatus serialStatus,
        UUID locationId,
        UUID projectId,
        UUID deliveredPartnerId,
        OriginType originType) {

    public EquipmentFilter {
        serialNo = serialNo == null || serialNo.isBlank() ? null : serialNo.strip();
        statuses = statuses == null ? List.of() : List.copyOf(statuses);
    }
}
