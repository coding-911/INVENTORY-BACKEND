package kr.co.unipoint.asset.equipment.domain;

import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * 장비 1대의 보증 행(INV-25). 바꾸기 규칙(#75·#95)을 갖는다.
 *
 * @param status {@code CONFIRMED}·{@code UNKNOWN}
 * @param basis {@code DELIVERY}·{@code MANUFACTURER}·{@code PURCHASE}·{@code MANUAL}
 */
public record WarrantyRecord(
        UUID id, String status, LocalDate startDate, LocalDate endDate, String basis, String note, int version) {

    /** 두 날짜가 다 있으면 확인됨, 하나라도 없으면 미확인. */
    public static String statusOf(LocalDate startDate, LocalDate endDate) {
        return startDate != null && endDate != null ? "CONFIRMED" : "UNKNOWN";
    }

    /** 날짜가 바뀌는가. 바뀌면 보증 변경 이력에 남긴다. */
    public boolean datesChange(LocalDate newStart, LocalDate newEnd) {
        return !Objects.equals(startDate, newStart) || !Objects.equals(endDate, newEnd);
    }

    /**
     * 이미 넣은 날짜를 바꾸거나 지우는가(#75). 그러면 사유가 있어야 한다. 비어 있던 날짜를 채우는 것은 해당하지 않는다.
     */
    public boolean changesEnteredDate(LocalDate newStart, LocalDate newEnd) {
        return (startDate != null && !startDate.equals(newStart)) || (endDate != null && !endDate.equals(newEnd));
    }
}
