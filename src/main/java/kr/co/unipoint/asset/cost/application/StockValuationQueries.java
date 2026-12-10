package kr.co.unipoint.asset.cost.application;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import kr.co.unipoint.asset.cost.application.StockValuationView.ProductRef;
import kr.co.unipoint.asset.cost.domain.MovingAverageBook.Movement;

/** 창고 재고 평가액 계산에 쓰는 원장 읽기. 확정된 자사 소유 행만 보고, 취소된 행과 취소 행은 처리가 없던 것으로 뺀다. */
public interface StockValuationQueries {

    /** asOfDate까지의 자사 소유 원장 행을 처리 묶음마다(업무 날짜 → 확정 순) 넘긴다. 단가를 읽어 {@link Movement#price()}에 채운다. */
    void replay(LocalDate asOfDate, Consumer<List<Movement>> transactions);

    /** 조건에 맞는 제품별 자사 소유 수량(0보다 큰 것만), Item Code 순. */
    List<Holding> holdings(StockValuationFilter filter);

    /** @param locationIds 이 제품 재고가 있는 위치(조건 안) */
    record Holding(ProductRef product, int quantity, List<UUID> locationIds) {}
}
