package kr.co.unipoint.asset.inventory.domain;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.OwnedProduct;
import kr.co.unipoint.asset.inventory.api.StockCondition;

/** 현재 재고 행 ({@code inventory.stock_balances}, INV-03·04·05). 구현은 {@code infrastructure/persistence}. */
public interface StockBalances {

    /**
     * 재고 키 순서로 현재 재고 행을 잠근다(FOR UPDATE). 없는 키는 0으로 만든 뒤 잠근다. 같은 키를 다루는 처리는 여기서 차례를 기다린다.
     *
     * @return 키 → 지금 수량
     */
    Map<StockKey, Integer> lock(Collection<StockKey> keys);

    /** 잠근 행에 수량을 더한다. 원장 줄과 같은 트랜잭션에서 부른다(INV-04). */
    void add(Map<StockKey, Integer> deltas);

    /** 그 제품·소유들의 자사 창고 위치 정상 재고 행(수량 0인 행 포함)의 키. 잠그지 않는다. 보유 배정 검사(INV-35)가 잠글 키를 고른다. */
    default List<StockKey> internalAvailable(Collection<OwnedProduct> owned) {
        return internalKeys(owned, StockCondition.AVAILABLE);
    }

    /** 그 제품·소유들의 자사 창고 위치 {@code condition} 재고 행(수량 0인 행 포함)의 키. 잠그지 않는다. 검수 대기 배정 검사(INV-81)도 쓴다. */
    List<StockKey> internalKeys(Collection<OwnedProduct> owned, StockCondition condition);

    /** 주어진 위치 중 자사 창고 위치. */
    Set<UUID> internalLocations(Collection<UUID> locationIds);
}
