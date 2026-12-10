package kr.co.unipoint.asset.cost.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.cost.application.StockValuationQueries.Holding;
import kr.co.unipoint.asset.cost.application.StockValuationView.Item;
import kr.co.unipoint.asset.cost.domain.MovingAverageBook;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 창고 재고 평가액 (API 목록 "창고 재고 평가액", 재고 원장 처리 규칙 14절, #80·#81). 권한은 컨트롤러가 본다. */
@Service
public class StockValuationService {

    private final StockValuationQueries queries;
    private final Clock clock;

    StockValuationService(StockValuationQueries queries, Clock clock) {
        this.queries = queries;
        this.clock = clock;
    }

    /**
     * 기준일까지의 원장으로 제품별 이동평균을 계산해 조건에 맞는 재고를 평가한다. 저장하지 않고 볼 때마다 계산한다(단가를 나중에 고칠 수 있다). 원장 읽기와 수량
     * 읽기가 같은 시점을 보도록 REPEATABLE READ로 읽는다. 기준일이 미래면 400.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public StockValuationView valuation(StockValuationFilter filter, Pageable pageable) {
        LocalDate today = LocalDate.now(clock);
        LocalDate asOf = filter.asOfDate() == null ? today : filter.asOfDate();
        if (asOf.isAfter(today)) {
            throw BusinessException.invalidField("asOfDate", "FUTURE", "기준일은 오늘까지 고릅니다");
        }
        MovingAverageBook book = new MovingAverageBook();
        queries.replay(asOf, book::post);
        List<Item> items = queries.holdings(filter.on(asOf)).stream()
                .map(h -> item(h, book))
                .toList();
        BigDecimal total = items.stream().map(Item::amountKrw).reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
        int unknown = items.stream().mapToInt(Item::unknownQuantity).sum();
        int from = (int) Math.min(pageable.getOffset(), items.size());
        int to = Math.min(from + pageable.getPageSize(), items.size());
        return new StockValuationView(
                asOf, total, unknown, new PageImpl<>(items.subList(from, to), pageable, items.size()));
    }

    /** 단가를 아는 재고가 없으면 전부 단가 모름. 있으면 조건 안 위치들의 단가 모르는 수량. */
    private static Item item(Holding holding, MovingAverageBook book) {
        int quantity = holding.quantity();
        BigDecimal average = book.average(holding.product().id());
        int unknown = average == null
                ? quantity
                : Math.min(quantity, book.unknownQuantity(holding.product().id(), holding.locationIds()));
        BigDecimal amount = average == null
                ? BigDecimal.ZERO.setScale(2)
                : average.multiply(BigDecimal.valueOf(quantity - unknown))
                        .setScale(0, RoundingMode.HALF_UP)
                        .setScale(2);
        return new Item(
                holding.product(),
                quantity,
                average == null ? null : average.setScale(4, RoundingMode.HALF_UP),
                amount,
                unknown);
    }
}
