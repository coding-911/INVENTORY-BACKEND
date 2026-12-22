package kr.co.unipoint.asset.inventory;

import static kr.co.unipoint.asset.support.StockFixtures.newCode;
import static kr.co.unipoint.asset.support.StockFixtures.read;
import static kr.co.unipoint.asset.support.StockFixtures.today;
import static kr.co.unipoint.asset.support.TestLogins.xsrf;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.support.StockFixtures;
import kr.co.unipoint.asset.support.TestLogins;
import kr.co.unipoint.asset.support.TestcontainersConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 월 마감·해제와 오류 조정 (API 목록 "월 마감 목록", "월 마감 하기", "월 마감 해제", "재고 조정", 재고 원장 처리 규칙 9.3·#62·#63, INV-46·47·49·63·64·78).
 * 기준일이 속한 달을 실제로 마감하므로 다른 테스트가 그 달 날짜로 처리하지 않도록 가장 나중에 돌리고, 끝나면 마감을 지운다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Order(Integer.MAX_VALUE)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PeriodClosingApiTest {

    static final String BASE = "/api/v1/inventory/period-closing";
    static final String ADJUST = "/api/v1/inventory/adjustment";

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    StockFixtures fixtures;
    TestLogins logins;
    Cookie closer;
    Cookie adjuster;
    LocalDate cutover;
    YearMonth first;
    UUID location;

    /** 마감 전에 그달 날짜로 넣어 둔 처리들 */
    UUID product;

    String opening;
    UUID serialProduct;
    String serialOpening;
    String equipment;
    UUID poProduct;
    UUID poLine;
    String receipt;

    @BeforeAll
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        closer = logins.loginWithPermissions("CLOSING");
        adjuster = logins.loginWithPermissions("STOCK_ADJUST", "STOCK_OPERATE");
        cutover = fixtures.cutover();
        first = YearMonth.from(cutover);
        location = fixtures.internalLocation();

        product = fixtures.product(false);
        opening = read(fixtures.open(adjuster, product, location, 10, null), "$.data.id");

        serialProduct = fixtures.product(true);
        MvcTestResult serial = fixtures.open(
                adjuster,
                serialProduct,
                location,
                2,
                "[{\"serialNo\":\"%s\"},{\"serialNo\":\"%s\"}]".formatted(newCode("SN"), newCode("SN")));
        serialOpening = read(serial, "$.data.id");
        equipment = read(serial, "$.data.lines[0].equipment.id");

        poProduct = fixtures.product(false);
        UUID document = purchaseDocument();
        poLine = jdbc.sql("""
                        INSERT INTO project.trade_lines (document_id, line_no, product_id, quantity, route, created_by)
                        VALUES (:document, 1, :product, 10, 'WAREHOUSE', uuidv7()) RETURNING id
                        """)
                .param("document", document)
                .param("product", poProduct)
                .query(UUID.class)
                .single();
        MvcTestResult received = fixtures.post(
                logins.loginWithPermissions("STOCK_OPERATE", "RECORD_CORRECT"),
                "/api/v1/delivery/receipt",
                """
                {"businessDate":"%s","tradeDocumentId":"%s","lines":[
                 {"tradeLineId":"%s","locationId":"%s","quantity":5}]}
                """.formatted(cutover, document, poLine, location));
        assertThat(received).hasStatus(HttpStatus.CREATED);
        receipt = read(received, "$.data.id");
    }

    @AfterAll
    void cleanUp() {
        jdbc.sql("DELETE FROM cost.closing_valuations").update();
        jdbc.sql("DELETE FROM inventory.period_closing_events").update();
        jdbc.sql("DELETE FROM inventory.monthly_stock_snapshots").update();
        jdbc.sql("DELETE FROM inventory.period_closings").update();
    }

    @Test
    @Order(1)
    void 마감할_수_없는_달은_이유와_함께_막는다() {
        assertThat((String) read(close(first.minusMonths(1)), "$.data.details.reason"))
                .isEqualTo("BEFORE_CUTOVER");
        MvcTestResult current = close(YearMonth.now(java.time.ZoneId.of("Asia/Seoul")));
        assertThat(current).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(current).bodyJson().extractingPath("$.code").isEqualTo("PERIOD_STATE_INVALID");
        assertThat(current).bodyJson().extractingPath("$.data.details.reason").isEqualTo("NOT_ENDED");
        if (first.plusMonths(1).isBefore(YearMonth.from(today()))) {
            assertThat((String) read(close(first.plusMonths(1)), "$.code")).isEqualTo("PERIOD_ORDER");
        }
        assertThat((String) read(reopen(first, "{\"reason\":\"잘못\"}"), "$.data.details.reason"))
                .isEqualTo("NOT_CLOSED");
        MvcTestResult format = fixtures.post(closer, BASE + "/2026-13/close", "{}");
        assertThat(format).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(format).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("period");
    }

    @Test
    @Order(1)
    void 달_목록은_최근_달부터_페이지로_주고_달_상세는_범위_밖이면_404() {
        YearMonth current = YearMonth.now(java.time.ZoneId.of("Asia/Seoul"));
        long months = java.time.temporal.ChronoUnit.MONTHS.between(first, current) + 1;

        MvcTestResult page = fixtures.get(closer, BASE + "?page=1&size=1");
        assertThat(page).hasStatus(HttpStatus.OK);
        assertThat(page).bodyJson().extractingPath("$.data.totalCount").isEqualTo((int) months);
        assertThat(page).bodyJson().extractingPath("$.data.items.length()").isEqualTo(1);
        assertThat(page).bodyJson().extractingPath("$.data.items[0].period").isEqualTo(current.toString());
        assertThat(page).bodyJson().extractingPath("$.data.cutoverDate").isEqualTo(cutover.toString());
        assertThat(page).bodyJson().doesNotHavePath("$.data.items[0].events");

        MvcTestResult last = fixtures.get(closer, BASE + "?page=" + months + "&size=1");
        assertThat(last).bodyJson().extractingPath("$.data.items[0].period").isEqualTo(first.toString());

        assertThat(fixtures.get(closer, BASE + "/" + first))
                .bodyJson()
                .extractingPath("$.data.period")
                .isEqualTo(first.toString());
        assertThat(fixtures.get(closer, BASE + "/" + first.minusMonths(1))).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(fixtures.get(closer, BASE + "/" + current.plusMonths(1))).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(fixtures.get(closer, BASE + "/2026-13")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    @Order(2)
    void INV49_그달_기준일의_실사가_끝나지_않았으면_마감할_수_없다() {
        String countNo = newCode("SC-");
        UUID count = jdbc.sql("""
                        INSERT INTO inventory.stock_counts (count_no, base_date, assignee_id, status, created_by)
                        VALUES (:no, :date, uuidv7(), 'PREPARED', uuidv7()) RETURNING id
                        """)
                .param("no", countNo)
                .param("date", cutover)
                .query(UUID.class)
                .single();
        try {
            MvcTestResult list = fixtures.get(closer, BASE + "?size=200");
            assertThat(read(list, "$.data.items[?(@.period=='%s')].unfinishedStockCounts".formatted(first))
                            .toString())
                    .isEqualTo("[1]");
            MvcTestResult detail = fixtures.get(closer, BASE + "/" + first);
            assertThat(detail)
                    .bodyJson()
                    .extractingPath("$.data.unfinishedCountNos[0]")
                    .isEqualTo(countNo);

            MvcTestResult result = close(first);
            assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
            assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("PERIOD_STOCK_COUNT_OPEN");
            assertThat(result)
                    .bodyJson()
                    .extractingPath("$.data.details.countNos[0]")
                    .isEqualTo(countNo);
        } finally {
            jdbc.sql("UPDATE inventory.stock_counts SET status = 'CANCELLED' WHERE id = :id")
                    .param("id", count)
                    .update();
        }
    }

    @Test
    @Order(3)
    void INV78_해결되지_않은_정합성_점검_결과가_있으면_마감할_수_없다() {
        setBalance(product, 9);
        try {
            MvcTestResult result = close(first);
            assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
            assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("PERIOD_INTEGRITY_OPEN");
            assertThat((Integer) read(result, "$.data.details.openCount")).isPositive();
            // 마감은 실패해도 점검 결과는 남는다
            assertThat((Integer) read(fixtures.get(closer, BASE), "$.data.openIntegrityCount"))
                    .isPositive();
        } finally {
            setBalance(product, 10);
        }
    }

    @Test
    @Order(4)
    void INV46_마감하면_스냅샷을_남기고_그달_날짜의_처리를_막는다() {
        MvcTestResult result = close(first);

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo("CLOSED");
        assertThat(result).bodyJson().extractingPath("$.data.snapshotVersion").isEqualTo(1);
        assertThat(result).bodyJson().extractingPath("$.data.reopenable").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.data.events[0].action").isEqualTo("CLOSE");
        assertThat(snapshot(product, 1)).isEqualTo(10);

        // CO7: 마감 때 평가액을 저장하고, 마감한 달의 말일 평가액은 뒤에 단가를 넣어도 그대로다.
        Cookie cost = logins.loginWithPermissions("STOCK_ADJUST", "COST_VIEW", "COST_EDIT");
        String valuation = "/api/v1/cost/stock-valuation?productId=" + product + "&asOfDate=";
        UUID entry = jdbc.sql(
                        "SELECT id FROM inventory.ledger_entries WHERE transaction_id = :id AND quantity_delta > 0")
                .param("id", UUID.fromString(opening))
                .query(UUID.class)
                .single();
        assertThat(mvc.patch()
                        .uri("/api/v1/cost/opening-cost")
                        .cookie(cost)
                        .with(xsrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lines\":[{\"ledgerEntryId\":\"%s\",\"unitCost\":\"100\"}]}".formatted(entry))
                        .exchange())
                .hasStatus(HttpStatus.OK);
        MvcTestResult closedValue = fixtures.get(cost, valuation + first.atEndOfMonth());
        assertThat(closedValue).bodyJson().extractingPath("$.data.closedPeriod").isEqualTo(first.toString());
        assertThat(closedValue)
                .bodyJson()
                .extractingPath("$.data.items[0].quantity")
                .isEqualTo(10);
        assertThat(closedValue)
                .bodyJson()
                .extractingPath("$.data.items[0].unknownQuantity")
                .isEqualTo(10);
        assertThat(closedValue).bodyJson().extractingPath("$.data.totalKrw").isEqualTo("0.00");
        MvcTestResult live = fixtures.get(cost, valuation + today());
        assertThat(live).bodyJson().extractingPath("$.data.closedPeriod").isNull();
        assertThat(live).bodyJson().extractingPath("$.data.totalKrw").isEqualTo("1000.00");

        MvcTestResult posting =
                fixtures.opening(adjuster, cutover, fixtures.product(false), location, "AVAILABLE", 1, null);
        assertThat(posting).bodyJson().extractingPath("$.code").isEqualTo("PERIOD_CLOSED");
        assertThat((String) read(close(first), "$.data.details.reason")).isEqualTo("ALREADY_CLOSED");
        assertThat(fixtures.get(closer, BASE + "/" + first))
                .bodyJson()
                .extractingPath("$.data.status")
                .isEqualTo("CLOSED");
        assertThat(read(
                                fixtures.get(closer, BASE + "?size=200"),
                                "$.data.items[?(@.period=='%s')].status".formatted(first))
                        .toString())
                .contains("CLOSED");
    }

    @Test
    @Order(5)
    void INV63_오류_조정은_마감된_달의_처리를_이번_달에_바로잡는다() {
        MvcTestResult result = adjust(opening, today(), line(product, "AVAILABLE", -2, null, null, null));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.transactionType").isEqualTo("ADJUSTMENT");
        assertThat(result).bodyJson().extractingPath("$.data.reasonCode").isEqualTo("ERROR_CORRECTION");
        assertThat(result).bodyJson().extractingPath("$.data.source.type").isEqualTo("STOCK_TRANSACTION");
        assertThat(result).bodyJson().extractingPath("$.data.source.id").isEqualTo(opening);
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(8);
        // 마감 스냅샷은 그대로다
        assertThat(snapshot(product, 1)).isEqualTo(10);
    }

    @Test
    @Order(6)
    void INV64_원래_처리가_열린_달이거나_조정_날짜가_마감된_달이면_막는다() {
        String recent = read(
                fixtures.transfer(adjuster, today(), product, location, fixtures.internalLocation(), 1, null),
                "$.data.id");
        MvcTestResult open = adjust(recent, today(), line(product, "AVAILABLE", -1, null, null, null));
        assertThat(open).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(open).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("sourceTransactionId");
        assertThat(open).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("NOT_CLOSED");

        MvcTestResult closedDate = adjust(opening, cutover, line(product, "AVAILABLE", -1, null, null, null));
        assertThat(closedDate).bodyJson().extractingPath("$.code").isEqualTo("PERIOD_CLOSED");
    }

    @Test
    @Order(7)
    void 시리얼_제품은_뺄_장비와_새_시리얼을_받는다() {
        MvcTestResult minus = adjust(
                serialOpening,
                today(),
                line(serialProduct, "AVAILABLE", -1, null, "[\"%s\"]".formatted(equipment), null));
        assertThat(minus).hasStatus(HttpStatus.CREATED);
        // 원래 처리로 들어온 장비를 빼면 들어온 적 없는 것으로 본다
        assertThat(equipmentStatus(UUID.fromString(equipment))).isEqualTo("RECEIPT_CANCELLED");

        String serialNo = newCode("SN");
        MvcTestResult plus = adjust(
                serialOpening,
                today(),
                line(serialProduct, "AVAILABLE", 1, null, null, "[\"%s\"]".formatted(serialNo)));
        assertThat(plus).hasStatus(HttpStatus.CREATED);
        assertThat(jdbc.sql("SELECT count(*) FROM equipment.equipment WHERE serial_no = :no")
                        .param("no", serialNo)
                        .query(Integer.class)
                        .single())
                .isEqualTo(1);
        assertThat(fixtures.balance(serialProduct, location, "AVAILABLE")).isEqualTo(2);
    }

    @Test
    @Order(8)
    void 발주_입고를_조정하면_품목_처리_수량도_고친다() {
        MvcTestResult minus = adjust(receipt, today(), line(poProduct, "INSPECTION", -2, poLine, null, null));
        assertThat(minus).hasStatus(HttpStatus.CREATED);
        assertThat(fulfilled()).isEqualTo(3);

        // 줄인 조정을 취소하면 처리 수량이 다시 늘고, 다시 줄일 수 있다
        assertThat(reverse(read(minus, "$.data.id"))).hasStatus(HttpStatus.CREATED);
        assertThat(fulfilled()).isEqualTo(5);
        assertThat(adjust(receipt, today(), line(poProduct, "INSPECTION", -2, poLine, null, null)))
                .hasStatus(HttpStatus.CREATED);
        assertThat(fulfilled()).isEqualTo(3);

        MvcTestResult over = adjust(receipt, today(), line(poProduct, "INSPECTION", 8, poLine, null, null));
        assertThat(over).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(over).bodyJson().extractingPath("$.code").isEqualTo("RECEIPT_EXCEEDS_REMAINING");
        assertThat(fulfilled()).isEqualTo(3);

        MvcTestResult wrong = adjust(opening, today(), line(product, "AVAILABLE", -1, poLine, null, null));
        assertThat(wrong).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(wrong).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("lines[0].tradeLineId");

        // 늘리는 조정은 발주 입고처럼 예정 배정을 전환한다(#88 ⑥ 예정 배정 ≤ 발주 잔량)
        UUID project = jdbc.sql("""
                        SELECT d.project_id FROM project.trade_lines l
                        JOIN project.trade_documents d ON d.id = l.document_id WHERE l.id = :line
                        """).param("line", poLine).query(UUID.class).single();
        MvcTestResult planned = fixtures.post(adjuster, "/api/v1/allocation/planned", """
                {"projectId":"%s","sourceTradeLineId":"%s","quantity":2}
                """.formatted(project, poLine));
        assertThat(planned).hasStatus(HttpStatus.CREATED);
        MvcTestResult plus = adjust(receipt, today(), line(poProduct, "AVAILABLE", 2, poLine, null, null));
        assertThat(plus).hasStatus(HttpStatus.CREATED);
        assertThat(fulfilled()).isEqualTo(5);
        assertThat(jdbc.sql("""
                        SELECT source_type || ':' || (quantity - consumed_quantity) FROM allocation.allocations
                        WHERE source_trade_line_id = :line AND status = 'ACTIVE' AND quantity > consumed_quantity
                        """).param("line", poLine).query(String.class).list())
                .containsExactly("STOCK:2");

        // 늘린 조정을 취소하면 처리 수량이 다시 줄고 배정도 예정으로 돌아간다
        assertThat(reverse(read(plus, "$.data.id"))).hasStatus(HttpStatus.CREATED);
        assertThat(fulfilled()).isEqualTo(3);
    }

    @Test
    @Order(9)
    void 해제는_뒤_달부터_사유와_함께_하고_다시_마감하면_새_스냅샷_버전을_만든다() {
        assertThat(reopen(first, "{}")).hasStatus(HttpStatus.BAD_REQUEST);
        UUID later = jdbc.sql("""
                        INSERT INTO inventory.period_closings (period, status, closed_at) VALUES ('2999-01', 'CLOSED', now())
                        RETURNING id
                        """).query(UUID.class).single();
        try {
            assertThat((String) read(reopen(first, "{\"reason\":\"수량 잘못\"}"), "$.code"))
                    .isEqualTo("PERIOD_ORDER");
        } finally {
            jdbc.sql("DELETE FROM inventory.period_closings WHERE id = :id")
                    .param("id", later)
                    .update();
        }

        MvcTestResult reopened = reopen(first, "{\"reason\":\"수량 잘못\"}");
        assertThat(reopened).hasStatus(HttpStatus.OK);
        assertThat(reopened).bodyJson().extractingPath("$.data.status").isEqualTo("OPEN");
        assertThat(reopened).bodyJson().extractingPath("$.data.closedAt").isNull();
        assertThat(reopened)
                .bodyJson()
                .extractingPath("$.data.events[1].reason")
                .isEqualTo("수량 잘못");

        MvcTestResult again = close(first);
        assertThat(again).hasStatus(HttpStatus.OK);
        assertThat(again).bodyJson().extractingPath("$.data.snapshotVersion").isEqualTo(2);
        assertThat(snapshot(product, 1)).isEqualTo(10);
        assertThat(snapshot(product, 2)).isEqualTo(10);
        // 다시 마감하면 평가액도 새 버전으로 저장한다(그사이 넣은 단가가 들어간다).
        MvcTestResult value = fixtures.get(
                logins.loginWithPermissions("COST_VIEW"),
                "/api/v1/cost/stock-valuation?productId=" + product + "&asOfDate=" + first.atEndOfMonth());
        assertThat(value).bodyJson().extractingPath("$.data.closedPeriod").isEqualTo(first.toString());
        assertThat(value).bodyJson().extractingPath("$.data.totalKrw").isEqualTo("1000.00");
    }

    @Test
    @Order(10)
    void 마감_권한과_재고_조정_권한이_있어야_한다() {
        Cookie operator = logins.loginWithPermissions("STOCK_OPERATE");

        assertThat(fixtures.get(operator, BASE)).hasStatus(HttpStatus.OK);
        assertThat(fixtures.post(operator, BASE + "/" + first + "/reopen", "{\"reason\":\"x\"}"))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.post(
                        operator,
                        ADJUST,
                        adjustBody(opening, today(), line(product, "AVAILABLE", -1, null, null, null))))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    private MvcTestResult close(YearMonth period) {
        return fixtures.post(closer, BASE + "/" + period + "/close", "{}");
    }

    private MvcTestResult reopen(YearMonth period, String body) {
        return fixtures.post(closer, BASE + "/" + period + "/reopen", body);
    }

    private MvcTestResult adjust(String source, LocalDate date, String line) {
        return fixtures.post(adjuster, ADJUST, adjustBody(source, date, line));
    }

    private MvcTestResult reverse(String transaction) {
        return fixtures.post(
                adjuster,
                "/api/v1/inventory/stock-transaction/%s/reversal".formatted(transaction),
                "{\"reason\":\"잘못 조정\"}");
    }

    private String adjustBody(String source, LocalDate date, String line) {
        return """
                {"businessDate":"%s","sourceTransactionId":"%s","reason":"수량 잘못 넣음","lines":[%s]}
                """.formatted(date, source, line);
    }

    private String line(
            UUID productId, String condition, int delta, UUID tradeLine, String equipmentIds, String serials) {
        return """
                {"productId":"%s","locationId":"%s","stockCondition":"%s","ownerType":"OWN","quantityDelta":%d,
                 "tradeLineId":%s,"equipmentIds":%s,"serials":%s}
                """.formatted(
                        productId,
                        location,
                        condition,
                        delta,
                        tradeLine == null ? "null" : "\"" + tradeLine + "\"",
                        equipmentIds,
                        serials);
    }

    private UUID purchaseDocument() {
        UUID project =
                jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, created_by)
                        VALUES (:code, '마감 시험', uuidv7()) RETURNING id
                        """).param("code", newCode("C-")).query(UUID.class).single();
        return jdbc.sql("""
                        INSERT INTO project.trade_documents
                            (project_id, trade_type, partner_id, document_no, document_date, status, created_by)
                        VALUES (:project, 'PURCHASE', :partner, :no, CURRENT_DATE, 'CONFIRMED', uuidv7()) RETURNING id
                        """)
                .param("project", project)
                .param("partner", fixtures.partner())
                .param("no", newCode("PO-"))
                .query(UUID.class)
                .single();
    }

    private int fulfilled() {
        return jdbc.sql("SELECT fulfilled_quantity FROM project.trade_lines WHERE id = :id")
                .param("id", poLine)
                .query(Integer.class)
                .single();
    }

    private String equipmentStatus(UUID id) {
        return jdbc.sql("SELECT status FROM equipment.equipment WHERE id = :id")
                .param("id", id)
                .query(String.class)
                .single();
    }

    private int snapshot(UUID productId, int version) {
        List<Integer> rows = jdbc.sql("""
                        SELECT quantity FROM inventory.monthly_stock_snapshots
                        WHERE period = :period AND snapshot_version = :version AND product_id = :product
                        """)
                .param("period", first.toString())
                .param("version", version)
                .param("product", productId)
                .query(Integer.class)
                .list();
        return rows.stream().mapToInt(Integer::intValue).sum();
    }

    private void setBalance(UUID productId, int quantity) {
        jdbc.sql("UPDATE inventory.stock_balances SET quantity = :q WHERE product_id = :p")
                .param("q", quantity)
                .param("p", productId)
                .update();
    }
}
