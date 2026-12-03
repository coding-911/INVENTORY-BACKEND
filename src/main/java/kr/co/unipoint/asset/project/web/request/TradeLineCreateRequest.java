package kr.co.unipoint.asset.project.web.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.UUID;
import kr.co.unipoint.asset.project.domain.TradeRoute;

/**
 * 거래 품목 하나.
 *
 * @param productId 사용 중인 제품(INV-70)
 * @param route 없으면 창고 경유
 */
public record TradeLineCreateRequest(
        @NotNull UUID productId, @NotNull @Positive Integer quantity, TradeRoute route, String note) {}
