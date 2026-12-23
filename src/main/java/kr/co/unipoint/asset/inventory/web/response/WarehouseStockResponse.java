package kr.co.unipoint.asset.inventory.web.response;

import java.util.Map;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.application.Refs.WarehouseRef;

/**
 * 응답 객체 {@code WarehouseStock} (API 명세서 3절).
 *
 * @param quantity 그 창고 위치들의 재고 합(모든 상태·소유). 재고가 없으면 0
 * @param conditionQuantities 상태별 수량. 재고가 없는 상태는 0
 */
public record WarehouseStockResponse(
        WarehouseRef warehouse,
        String address,
        boolean isActive,
        long quantity,
        Map<StockCondition, Long> conditionQuantities) {}
