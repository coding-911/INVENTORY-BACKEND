package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.domain.StockCountStatus;

/**
 * 실사 목록 검색 조건 (API 목록 "실사 목록").
 *
 * @param warehouseId·locationId·categoryId·productId 범위가 이 창고·위치·품목군·제품과 겹치는 실사
 * @param countNo 실사 번호에 들어 있는 글자
 */
public record StockCountFilter(
        List<StockCountStatus> statuses,
        UUID assigneeId,
        LocalDate baseDateFrom,
        LocalDate baseDateTo,
        UUID warehouseId,
        UUID locationId,
        UUID categoryId,
        UUID productId,
        String countNo) {

    public StockCountFilter {
        statuses = statuses == null ? List.of() : List.copyOf(statuses);
        countNo = countNo == null || countNo.isBlank() ? null : countNo.strip();
    }
}
