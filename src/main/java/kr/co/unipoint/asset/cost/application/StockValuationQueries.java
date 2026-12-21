package kr.co.unipoint.asset.cost.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.cost.application.StockValuationView.ProductRef;

/** 창고 재고 평가액 계산에 쓰는 원장 읽기. 확정된 자사 소유 행만 보고, 취소된 행과 취소 행은 처리가 없던 것으로 뺀다. */
public interface StockValuationQueries extends LedgerReplay {

    /** 조건에 맞는 제품별 자사 소유 수량(0보다 큰 것만), Item Code 순. */
    List<Holding> holdings(StockValuationFilter filter);

    /** @param locationIds 이 제품 재고가 있는 위치(조건 안) */
    record Holding(ProductRef product, int quantity, List<UUID> locationIds) {}

    /** asOfDate의 제품 × 위치별 자사 소유 수량(0이 아닌 것). 월 마감 평가액 저장에 쓴다. */
    List<LocationHolding> locationHoldings(LocalDate asOfDate);

    record LocationHolding(UUID productId, UUID locationId, int quantity) {}

    /** 그 달이 마감돼 있고 마감 때 저장한 평가액이 있으면 그 스냅샷 버전. */
    Optional<Integer> closedValuationVersion(YearMonth period);

    /** 마감 때 저장한 평가액에서 조건({@code asOfDate}는 보지 않는다)에 맞는 제품별 합, Item Code 순. */
    List<ClosedHolding> closedHoldings(YearMonth period, int snapshotVersion, StockValuationFilter filter);

    /**
     * @param unknownQuantity 조건 안 위치들의 단가 모르는 수량 합
     * @param movingAverageKrw 마감 때의 이동평균. 단가 아는 재고가 없었으면 null
     */
    record ClosedHolding(ProductRef product, int quantity, int unknownQuantity, BigDecimal movingAverageKrw) {}
}
