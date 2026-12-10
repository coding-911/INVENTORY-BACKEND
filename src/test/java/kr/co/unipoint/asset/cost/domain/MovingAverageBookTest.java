package kr.co.unipoint.asset.cost.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.cost.domain.MovingAverageBook.Movement;
import org.junit.jupiter.api.Test;

/** 제품별 이동평균 장부 (재고 원장 처리 규칙 14절, #80·#81). */
class MovingAverageBookTest {

    private static final String AVAILABLE = "AVAILABLE";
    private static final String INSPECTION = "INSPECTION";

    private final MovingAverageBook book = new MovingAverageBook();
    private final UUID ups = UUID.randomUUID();
    private final UUID cable = UUID.randomUUID();
    private final UUID shelf = UUID.randomUUID();
    private final UUID lender = UUID.randomUUID();
    private final List<UUID> everywhere = List.of(shelf, lender);

    @Test
    void 단가가_있는_입고가_평균을_바꾸고_출고는_그때_평균으로_나간다() {
        book.post(List.of(in("RECEIPT", ups, 2, null, "700")));
        book.post(List.of(in("RECEIPT", ups, 1, null, "1000")));
        assertThat(book.average(ups)).isEqualByComparingTo("800");

        book.post(List.of(out("ISSUE", ups, 2, null, null)));
        assertThat(book.average(ups)).isEqualByComparingTo("800");

        book.post(List.of(in("RECEIPT", ups, 1, null, "500")));
        assertThat(book.average(ups)).isEqualByComparingTo("650");
    }

    @Test
    void 단가_없는_입고는_평균에서_빠지고_수량_제품은_나가는_자리의_단가_모르는_것부터_나간다() {
        book.post(List.of(in("OPENING", cable, 3, null, null)));
        book.post(List.of(in("RECEIPT", cable, 2, null, "100")));
        book.post(List.of(new Movement("UNPLANNED_RECEIPT", cable, shelf, INSPECTION, 1, null, null, null)));
        assertThat(book.average(cable)).isEqualByComparingTo("100");
        assertThat(book.unknownQuantity(cable, everywhere)).isEqualTo(4);

        // 정상 재고에서 4개: 정상 자리의 모름 3 + 아는 것 1. 검수 대기의 모름 1은 남는다
        book.post(List.of(out("ISSUE", cable, 4, null, null)));
        assertThat(book.unknownQuantity(cable, everywhere)).isEqualTo(1);
        assertThat(book.average(cable)).isEqualByComparingTo("100");

        book.post(List.of(out("ISSUE", cable, 1, null, null)));
        assertThat(book.average(cable)).isNull();
    }

    @Test
    void 시리얼_장비는_그_장비가_단가를_아는지로_나간다() {
        UUID known = UUID.randomUUID();
        UUID unknown = UUID.randomUUID();
        book.post(List.of(in("RECEIPT", ups, 1, known, "900")));
        book.post(List.of(in("OPENING", ups, 1, unknown, null)));

        book.post(List.of(out("ISSUE", ups, 1, known, null)));

        assertThat(book.average(ups)).isNull();
        assertThat(book.unknownQuantity(ups, everywhere)).isEqualTo(1);
    }

    @Test
    void 이동_검수_판정_대여_출고는_원가와_단가_모름을_그대로_옮겨_평균이_변하지_않는다() {
        UUID equipment = UUID.randomUUID();
        UUID opened = UUID.randomUUID();
        book.post(List.of(in("RECEIPT", ups, 1, equipment, "900")));
        book.post(List.of(in("RECEIPT", ups, 1, null, "1100")));
        book.post(List.of(in("OPENING", ups, 1, opened, null)));

        book.post(List.of(
                new Movement("LOAN_OUT_ISSUE", ups, shelf, AVAILABLE, -1, equipment, null, null),
                new Movement("LOAN_OUT_ISSUE", ups, lender, AVAILABLE, 1, equipment, null, null)));
        book.post(List.of(
                new Movement("LOAN_OUT_ISSUE", ups, shelf, AVAILABLE, -1, opened, null, null),
                new Movement("LOAN_OUT_ISSUE", ups, lender, AVAILABLE, 1, opened, null, null)));

        assertThat(book.average(ups)).isEqualByComparingTo("1000");
        assertThat(book.unknownQuantity(ups, List.of(shelf))).isZero();
        assertThat(book.unknownQuantity(ups, List.of(lender))).isEqualTo(1);
    }

    @Test
    void 동급_모델_현물_회수는_내준_장비의_원가로_받는다() {
        UUID lent = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        book.post(List.of(in("RECEIPT", ups, 1, lent, "900")));

        book.post(List.of(
                new Movement("LOAN_OUT_SETTLE", ups, lender, AVAILABLE, -1, lent, null, null),
                new Movement("LOAN_OUT_SETTLE", other, shelf, INSPECTION, 1, UUID.randomUUID(), null, null)));

        assertThat(book.average(ups)).isNull();
        assertThat(book.average(other)).isEqualByComparingTo("900");
        assertThat(book.unknownQuantity(other, everywhere)).isZero();
    }

    @Test
    void 고객_반품은_나갈_때의_원가로_돌아온다() {
        UUID salesLine = UUID.randomUUID();
        book.post(List.of(in("RECEIPT", cable, 2, null, "100")));
        book.post(List.of(out("ISSUE", cable, 2, null, salesLine)));
        book.post(List.of(in("RECEIPT", cable, 2, null, "300")));

        book.post(List.of(returned(cable, 1, null, salesLine, null)));

        assertThat(book.average(cable)).isEqualByComparingTo("233.3333333333");
    }

    @Test
    void 출고_기록이_없는_반품은_직납_발주_단가_없으면_모름() {
        book.post(List.of(returned(ups, 1, UUID.randomUUID(), UUID.randomUUID(), "1200")));
        book.post(List.of(returned(ups, 1, UUID.randomUUID(), null, null)));

        assertThat(book.average(ups)).isEqualByComparingTo("1200");
        assertThat(book.unknownQuantity(ups, everywhere)).isEqualTo(1);
    }

    @Test
    void 재고_조정_증가는_그때_평균으로_들어오고_평균이_없으면_모름() {
        book.post(List.of(in("ADJUSTMENT", cable, 1, null, null)));
        assertThat(book.unknownQuantity(cable, everywhere)).isEqualTo(1);

        book.post(List.of(in("RECEIPT", cable, 2, null, "100")));
        book.post(List.of(in("ADJUSTMENT", cable, 1, null, null)));

        assertThat(book.average(cable)).isEqualByComparingTo("100");
        assertThat(book.unknownQuantity(cable, everywhere)).isEqualTo(1);
    }

    private Movement in(String type, UUID product, int quantity, UUID equipment, String price) {
        return new Movement(
                type,
                product,
                shelf,
                AVAILABLE,
                quantity,
                equipment,
                null,
                price == null ? null : new BigDecimal(price));
    }

    private Movement out(String type, UUID product, int quantity, UUID equipment, UUID salesLine) {
        return new Movement(type, product, shelf, AVAILABLE, -quantity, equipment, salesLine, null);
    }

    private Movement returned(UUID product, int quantity, UUID equipment, UUID salesLine, String directPrice) {
        return new Movement(
                "CUSTOMER_RETURN",
                product,
                shelf,
                INSPECTION,
                quantity,
                equipment,
                salesLine,
                directPrice == null ? null : new BigDecimal(directPrice));
    }
}
