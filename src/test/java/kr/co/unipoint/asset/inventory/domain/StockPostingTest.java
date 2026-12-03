package kr.co.unipoint.asset.inventory.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.domain.StockPosting.DailyDelta;
import org.junit.jupiter.api.Test;

/** 재고 키 순서와 수량 검사 (INV-03·14). */
class StockPostingTest {

    static final LocalDate D = LocalDate.of(2026, 11, 20);

    final StockKey a = key("00000000-0000-7000-8000-000000000001");
    final StockKey b = key("00000000-0000-7000-8000-000000000002");

    @Test
    void 같은_키는_합치고_재고_키_순서로_준다() {
        StockPosting posting = new StockPosting();
        posting.add(b, 3);
        posting.add(a, -2);
        posting.add(b, -3);

        assertThat(posting.deltas()).containsExactly(Map.entry(a, -2), Map.entry(b, 0));
        assertThat(posting.decreasingKeys()).containsExactly(a);
    }

    @Test
    void INV03_지금_재고보다_많이_빼면_막는다() {
        StockPosting posting = new StockPosting();
        posting.add(a, -3);

        assertThatThrownBy(() -> posting.checkAvailable(Map.of(a, 2)))
                .isInstanceOfSatisfying(BusinessException.class, e -> {
                    assertThat(e.errorCode()).isEqualTo(ErrorCode.STOCK_INSUFFICIENT);
                    assertThat(e.invariant()).isEqualTo("INV-03");
                });
        assertThatCode(() -> posting.checkAvailable(Map.of(a, 3))).doesNotThrowAnyException();
    }

    @Test
    void INV14_처리_날짜부터_오늘까지_하루라도_음수가_되면_막는다() {
        StockPosting posting = new StockPosting();
        posting.add(a, -2);
        // 지금 3 = D에 1 + D+1에 −1(→0) + D+2에 +3(→3)
        Map<StockKey, List<DailyDelta>> later =
                Map.of(a, List.of(new DailyDelta(D.plusDays(1), -1), new DailyDelta(D.plusDays(2), 3)));

        assertThatThrownBy(() -> posting.checkPastDates(Map.of(a, 3), later, D))
                .isInstanceOfSatisfying(BusinessException.class, e -> {
                    assertThat(e.errorCode()).isEqualTo(ErrorCode.STOCK_NEGATIVE_ON_PAST_DATE);
                    assertThat(e.invariant()).isEqualTo("INV-14");
                });

        StockPosting one = new StockPosting();
        one.add(a, -1);
        assertThatThrownBy(() -> one.checkPastDates(Map.of(a, 3), later, D)).isInstanceOf(BusinessException.class);

        StockPosting fine = new StockPosting();
        fine.add(a, -1);
        Map<StockKey, List<DailyDelta>> rising = Map.of(a, List.of(new DailyDelta(D.plusDays(1), 2)));
        assertThatCode(() -> fine.checkPastDates(Map.of(a, 3), rising, D)).doesNotThrowAnyException();
    }

    private static StockKey key(String productId) {
        return StockKey.of(
                UUID.fromString(productId),
                UUID.fromString("00000000-0000-7000-8000-0000000000aa"),
                StockCondition.AVAILABLE,
                OwnerType.OWN,
                null,
                "x");
    }
}
