package kr.co.unipoint.asset.inventory.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.domain.StockCountScopeType;

/**
 * 실사 준비 요청 (API 목록 "실사 준비 (만들기)").
 *
 * @param scopes 위치 범위면 줄마다 창고나 위치(품목군·제품은 더 좁힐 때), 제품 범위면 줄마다 품목군이나 제품(창고·위치는 더 좁힐 때). 창고는 그
 *     위치로, 품목군은 그 제품으로 펼쳐 저장한다
 * @param baseDate 실사 기준일. 오늘이나 그 뒤. 이날 시작하고, 차이는 이 날짜로 조정한다
 * @param assigneeId 담당자(사용 중인 계정). 차이를 반려하면 알림을 받는다
 */
public record StockCountPrepareRequest(
        @NotNull StockCountScopeType scopeType,
        @NotEmpty List<@NotNull @Valid Scope> scopes,
        @NotNull LocalDate baseDate,
        @NotNull UUID assigneeId,
        String note) {

    public record Scope(UUID warehouseId, UUID locationId, UUID categoryId, UUID productId) {}
}
