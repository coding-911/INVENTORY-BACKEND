package kr.co.unipoint.asset.project.web.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.UUID;
import kr.co.unipoint.asset.project.domain.TradeRoute;

/**
 * 수정할 때의 거래 품목 하나.
 *
 * @param id 기존 줄. 새 줄이면 비운다
 * @param route 없으면 창고 경유
 * @param openingFulfilledQuantity 기준일 이전 처리 수량. {@code STOCK_ADJUST}만, 첫 월 마감 전까지 바꿀 수 있다(INV-55). 없으면 그대로
 */
public record TradeLineUpdateRequest(
        UUID id,
        @NotNull UUID productId,
        @NotNull @Positive Integer quantity,
        TradeRoute route,
        @PositiveOrZero Integer openingFulfilledQuantity,
        String note) {}
