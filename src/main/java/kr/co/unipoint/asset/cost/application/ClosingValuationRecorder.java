package kr.co.unipoint.asset.cost.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import kr.co.unipoint.asset.cost.domain.ClosingValuations;
import kr.co.unipoint.asset.cost.domain.ClosingValuations.Row;
import kr.co.unipoint.asset.cost.domain.MovingAverageBook;
import kr.co.unipoint.asset.inventory.api.PeriodClosed;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 월 마감 때 그달 말일 기준 창고 재고 평가액을 저장한다 (재고 원장 처리 규칙 14절, CO7·ISS-4). 마감된 달에 비어 있던 단가를 나중에 넣어도(INV-85) 마감한 달의
 * 말일 평가액은 바뀌지 않는다. 마감 트랜잭션 안에서 동기로 받는다: 그달 날짜의 처리와 그달 귀속 금액 수정은 마감 잠금으로 기다리고 있다.
 */
@Component
class ClosingValuationRecorder {

    private final StockValuationQueries queries;
    private final ClosingValuations valuations;

    ClosingValuationRecorder(StockValuationQueries queries, ClosingValuations valuations) {
        this.queries = queries;
        this.valuations = valuations;
    }

    @EventListener
    public void onPeriodClosed(PeriodClosed closed) {
        LocalDate asOf = closed.period().atEndOfMonth();
        MovingAverageBook book = new MovingAverageBook();
        queries.replay(asOf, book::post);
        List<Row> rows = queries.locationHoldings(asOf).stream()
                .map(h -> {
                    BigDecimal average = book.average(h.productId());
                    int unknown = h.quantity() > 0 ? book.unknownQuantity(h.productId(), List.of(h.locationId())) : 0;
                    return new Row(h.productId(), h.locationId(), h.quantity(), unknown, average);
                })
                .toList();
        valuations.save(closed.period(), closed.snapshotVersion(), rows);
    }
}
