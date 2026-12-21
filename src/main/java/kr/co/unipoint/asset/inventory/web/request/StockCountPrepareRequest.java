package kr.co.unipoint.asset.inventory.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.MinDate;

/**
 * 실사 준비 요청 (API 목록 "실사 준비 (만들기)").
 *
 * @param scopes 줄마다 (창고·위치·비움=전체) × (품목군·제품·비움=전체). 창고와 위치, 품목군과 제품은 하나만이고 적어도 한 칸은 넣는다. 창고·품목군은
 *     그 안의 모든 위치·제품이고, 실사 중에 생긴 것도 든다
 * @param baseDate 실사 기준일. 오늘이나 그 뒤. 이날 시작하고, 차이는 이 날짜로 조정한다
 * @param assigneeId 담당자({@code STOCK_OPERATE}가 있는 사용 중인 계정, "재고 담당자 목록"). 차이를 반려하면 알림을 받는다
 */
public record StockCountPrepareRequest(
        @NotEmpty List<@NotNull @Valid Scope> scopes,
        @NotNull @MinDate LocalDate baseDate,
        @NotNull UUID assigneeId,
        String note) {

    public record Scope(UUID warehouseId, UUID locationId, UUID categoryId, UUID productId) {}
}
