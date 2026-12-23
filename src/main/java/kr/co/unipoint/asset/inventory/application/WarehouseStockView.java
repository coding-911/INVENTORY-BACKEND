package kr.co.unipoint.asset.inventory.application;

import java.util.Map;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.application.Refs.WarehouseRef;

/** 창고별 재고의 한 줄: 창고 하나와 그 창고 위치들의 재고 합 (응답 객체 {@code WarehouseStock}, API 명세서 3절). 재고가 없으면 모두 0. */
public record WarehouseStockView(
        WarehouseRef warehouse,
        String address,
        boolean isActive,
        long quantity,
        Map<StockCondition, Long> conditionQuantities) {}
