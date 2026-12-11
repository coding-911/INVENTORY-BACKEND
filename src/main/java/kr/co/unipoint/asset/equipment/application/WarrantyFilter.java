package kr.co.unipoint.asset.equipment.application;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.equipment.domain.EquipmentStatus;

/**
 * 보증 목록 조건. 비어 있는 조건은 보지 않는다. 입고 취소된 장비는 늘 뺀다.
 *
 * @param status 보증 상태 {@code CONFIRMED}·{@code UNKNOWN}. 보증 행이 없는 장비는 {@code UNKNOWN}
 * @param serialNo 시리얼에 들어 있는 글자(3자 이상)
 * @param inherited true면 이어받은 보증만, false면 이어받지 않은 것만
 * @param expiringFrom 만료 알림과 같은 목록: 납품 완료·임시 설치 장비 중 만료일이 이날부터
 * @param expiringTo 이날까지(만료 알림과 같은 목록)
 */
public record WarrantyFilter(
        String status,
        LocalDate endDateFrom,
        LocalDate endDateTo,
        UUID productId,
        UUID projectId,
        UUID deliveredPartnerId,
        String serialNo,
        Boolean inherited,
        List<EquipmentStatus> equipmentStatuses,
        LocalDate expiringFrom,
        LocalDate expiringTo) {

    public WarrantyFilter {
        serialNo = serialNo == null || serialNo.isBlank() ? null : serialNo.strip();
        if (serialNo != null && serialNo.codePointCount(0, serialNo.length()) < EquipmentFilter.MIN_SERIAL_LENGTH) {
            throw BusinessException.invalidField("serialNo", "SIZE", "시리얼은 3자 이상 넣어 주세요");
        }
        equipmentStatuses = equipmentStatuses == null ? List.of() : List.copyOf(equipmentStatuses);
    }
}
