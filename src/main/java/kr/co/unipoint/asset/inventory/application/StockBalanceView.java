package kr.co.unipoint.asset.inventory.application;

import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockAllocations.ProductAllocation;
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
 * @param allocatedQuantity 제품별로 묶었을 때 활성 보유 배정의 남은 수량 합(창고·소유 무관). 아니면 null
 * @param allocatableQuantity 제품별로 묶었을 때 배정 가능 수량 조회와 같은 값(자사 창고 정상 재고 − 활성 보유 배정, 소유마다 0 아래로 내려가지 않음). 배정
 *     수량과 함께 필터와 상관없이 제품 전체 기준. 아니면 null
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
        Long allocatableQuantity) {

    /** 제품별 묶음에 allocation이 센 배정·배정 가능 수량을 붙인다. 결과에 없는 제품은 둘 다 0. 제품별 묶음이 아니면 그대로. */
    public StockBalanceView withAllocation(Map<UUID, ProductAllocation> byProduct) {
        if (allocatedQuantity == null) {
            return this;
        }
        ProductAllocation found = byProduct.getOrDefault(product.id(), NONE);
        return new StockBalanceView(
                product,
                location,
                warehouse,
                stockCondition,
                ownerType,
                ownerPartner,
                quantity,
                conditionQuantities,
                found.allocated(),
                found.allocatable());
    }

    private static final ProductAllocation NONE = new ProductAllocation(0, 0);
}
