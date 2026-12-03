package kr.co.unipoint.asset.inventory.application;

import java.util.Map;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.application.Refs.LocationRef;
import kr.co.unipoint.asset.inventory.application.Refs.PartnerRef;
import kr.co.unipoint.asset.inventory.application.Refs.ProductRef;
import kr.co.unipoint.asset.inventory.application.Refs.WarehouseRef;

/**
 * 재고 목록의 한 줄 (응답 객체 {@code StockBalance}, API 명세서 3절). 묶지 않으면 재고 키 하나, 제품별로 묶으면 위치·상태·소유가 null이고, 위치별로 묶으면
 * 제품·상태·소유가 null이다.
 *
 * @param warehouse 자사 창고 위치만. 외부 위치·제품별 묶음은 null
 * @param conditionQuantities 묶었을 때 상태별 수량. 묶지 않으면 null
 * @param allocatedQuantity 제품별로 묶었을 때 배정 수량(배정 기능 전에는 0). 아니면 null
 * @param allocatableQuantity 제품별로 묶었을 때 배정 가능 수량 = 정상 수량 − 배정 수량. 아니면 null
 */
public record StockBalanceView(
        ProductRef product,
        LocationRef location,
        WarehouseRef warehouse,
        StockCondition stockCondition,
        OwnerType ownerType,
        PartnerRef ownerPartner,
        long quantity,
        Map<StockCondition, Long> conditionQuantities,
        Long allocatedQuantity,
        Long allocatableQuantity) {}
