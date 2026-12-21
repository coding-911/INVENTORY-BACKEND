package kr.co.unipoint.asset.cost.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.cost.application.StockValuationView.Item;
import kr.co.unipoint.asset.cost.application.StockValuationView.ProductRef;
import kr.co.unipoint.asset.cost.domain.MovingAverageBook;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 창고 재고 평가액 (API 목록 "창고 재고 평가액", 재고 원장 처리 규칙 14절, #80·#81). 권한은 컨트롤러가 본다. */
@Service
public class StockValuationService {

    /** 정렬할 수 있는 항목(api-spec 1.7). 계산한 값이라 SQL이 아니라 여기서 정렬한다. 빈 값은 뒤에 둔다. */
    private static final Map<String, Comparator<Item>> SORTS = Map.of(
            "itemCode", Comparator.comparing(i -> i.product().itemCode()),
            "productName", Comparator.comparing(i -> i.product().productName()),
            "quantity", Comparator.comparingInt(Item::quantity),
            "movingAverageKrw",
                    Comparator.comparing(Item::movingAverageKrw, Comparator.nullsLast(Comparator.naturalOrder())),
            "amountKrw", Comparator.comparing(Item::amountKrw),
            "unknownQuantity", Comparator.comparingInt(Item::unknownQuantity));

    private final StockValuationQueries queries;
    private final Clock clock;

    StockValuationService(StockValuationQueries queries, Clock clock) {
        this.queries = queries;
        this.clock = clock;
    }

    /**
     * 기준일까지의 원장으로 제품별 이동평균을 계산해 조건에 맞는 재고를 평가한다. 볼 때마다 계산한다(단가를 나중에 고칠 수 있다). 기준일이 마감된 달의 말일이면 마감
     * 때 저장한 값을 보인다(CO7: 마감 뒤에 비어 있던 단가를 넣어도 마감한 숫자는 그대로다). 원장 읽기와 수량 읽기가 같은 시점을 보도록 REPEATABLE READ로
     * 읽는다. 기준일이 미래면 400.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public StockValuationView valuation(StockValuationFilter filter, Pageable pageable) {
        LocalDate today = LocalDate.now(clock);
        LocalDate asOf = filter.asOfDate() == null ? today : filter.asOfDate();
        if (asOf.isAfter(today)) {
            throw BusinessException.invalidField("asOfDate", "FUTURE", "기준일은 오늘까지 고릅니다");
        }
        Comparator<Item> order = order(pageable.getSort());
        YearMonth month = YearMonth.from(asOf);
        Optional<Integer> closed =
                asOf.equals(month.atEndOfMonth()) ? queries.closedValuationVersion(month) : Optional.empty();
        List<Item> items = new ArrayList<>(
                closed.map(version -> closedItems(month, version, filter)).orElseGet(() -> liveItems(filter.on(asOf))));
        if (filter.unknownOnly()) {
            items.removeIf(item -> item.unknownQuantity() == 0);
        }
        if (order != null) {
            items.sort(order);
        }
        BigDecimal total = items.stream().map(Item::amountKrw).reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
        int unknown = items.stream().mapToInt(Item::unknownQuantity).sum();
        int from = (int) Math.min(pageable.getOffset(), items.size());
        int to = Math.min(from + pageable.getPageSize(), items.size());
        return new StockValuationView(
                asOf,
                closed.isPresent() ? month.toString() : null,
                total,
                unknown,
                new PageImpl<>(items.subList(from, to), pageable, items.size()));
    }

    private List<Item> liveItems(StockValuationFilter filter) {
        MovingAverageBook book = new MovingAverageBook();
        queries.replay(filter.asOfDate(), book::post);
        return queries.holdings(filter).stream()
                .map(h -> item(
                        h.product(),
                        h.quantity(),
                        book.average(h.product().id()),
                        book.unknownQuantity(h.product().id(), h.locationIds())))
                .toList();
    }

    private List<Item> closedItems(YearMonth period, int version, StockValuationFilter filter) {
        return queries.closedHoldings(period, version, filter).stream()
                .map(h -> item(h.product(), h.quantity(), h.movingAverageKrw(), h.unknownQuantity()))
                .toList();
    }

    /**
     * 단가를 아는 재고가 없으면 전부 단가 모름. 있으면 조건 안 위치들의 단가 모르는 수량.
     *
     * @param unknownInPlaces 조건 안 위치들의 단가 모르는 수량
     */
    private static Item item(ProductRef product, int quantity, BigDecimal average, int unknownInPlaces) {
        int unknown = average == null ? quantity : Math.min(quantity, unknownInPlaces);
        BigDecimal amount = average == null
                ? BigDecimal.ZERO.setScale(2)
                : average.multiply(BigDecimal.valueOf(quantity - unknown))
                        .setScale(0, RoundingMode.HALF_UP)
                        .setScale(2);
        return new Item(
                product, quantity, average == null ? null : average.setScale(4, RoundingMode.HALF_UP), amount, unknown);
    }

    /** 정렬을 주지 않으면 null(Item Code 순 그대로). 값이 같으면 Item Code 순이 남는다(안정 정렬). */
    private static Comparator<Item> order(Sort sort) {
        Comparator<Item> order = null;
        for (Sort.Order o : sort) {
            Comparator<Item> by = SORTS.get(o.getProperty());
            if (by == null) {
                throw BusinessException.invalidField("sort", "NOT_SORTABLE", "정렬할 수 없는 항목입니다: " + o.getProperty());
            }
            if ("movingAverageKrw".equals(o.getProperty())) {
                // 단가 모름(null)은 오름차순·내림차순 모두 뒤에 둔다.
                Comparator<BigDecimal> value = o.isAscending() ? Comparator.naturalOrder() : Comparator.reverseOrder();
                by = Comparator.comparing(Item::movingAverageKrw, Comparator.nullsLast(value));
            } else if (o.isDescending()) {
                by = by.reversed();
            }
            order = order == null ? by : order.thenComparing(by);
        }
        return order;
    }
}
