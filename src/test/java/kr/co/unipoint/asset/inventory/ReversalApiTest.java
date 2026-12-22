package kr.co.unipoint.asset.inventory;

import static kr.co.unipoint.asset.support.StockFixtures.newCode;
import static kr.co.unipoint.asset.support.StockFixtures.read;
import static kr.co.unipoint.asset.support.StockFixtures.today;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import kr.co.unipoint.asset.support.StockFixtures;
import kr.co.unipoint.asset.support.TestLogins;
import kr.co.unipoint.asset.support.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** 처리 취소 (API 목록 "처리 취소", 재고 원장 처리 규칙 10절, INV-10·11·12). {@code STOCK_OPERATE}. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ReversalApiTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    StockFixtures fixtures;
    TestLogins logins;
    Cookie adjuster;
    Cookie operator;
    UUID location;
    UUID other;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        adjuster = logins.loginWithPermissions("STOCK_ADJUST", "STOCK_OPERATE");
        operator = logins.loginWithPermissions("STOCK_OPERATE");
        location = fixtures.internalLocation();
        other = fixtures.internalLocation();
    }

    @Test
    void INV11_옮기기의_한_줄만_골라도_짝과_함께_원래_날짜로_취소하고_재고가_돌아온다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 10, null);
        MvcTestResult moved = fixtures.transfer(operator, today().minusDays(2), product, location, other, 4, null);
        String transaction = read(moved, "$.data.id");
        String outLine = read(moved, "$.data.lines[0].id");

        MvcTestResult result = reverse(operator, transaction, "\"lineIds\":[\"%s\"]".formatted(outLine));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.transactionType").isEqualTo("REVERSAL");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.relatedTransactionId")
                .isEqualTo(transaction);
        assertThat(result).bodyJson().extractingPath("$.data.reason").isEqualTo("잘못 넣음");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.businessDate")
                .isEqualTo(today().minusDays(2).toString());
        assertThat(result).bodyJson().extractingPath("$.data.lines.length()").isEqualTo(2);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].quantityDelta")
                .isEqualTo(4);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].reversalOfEntryId")
                .isEqualTo(outLine);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[1].quantityDelta")
                .isEqualTo(-4);
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(10);
        assertThat(fixtures.balance(product, other, "AVAILABLE")).isZero();
        assertThat(fixtures.get(operator, "/api/v1/inventory/stock-transaction/{id}", transaction))
                .bodyJson()
                .extractingPath("$.data.reversedBy.length()")
                .isEqualTo(2);
    }

    @Test
    void INV10_취소한_줄과_취소_묶음은_다시_취소할_수_없다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 5, null);
        String transaction = read(fixtures.transfer(operator, today(), product, location, other, 2, null), "$.data.id");
        String reversal = read(reverse(operator, transaction, null), "$.data.id");

        MvcTestResult again = reverse(operator, transaction, null);
        assertThat(again).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(again).bodyJson().extractingPath("$.code").isEqualTo("REVERSAL_NOT_ALLOWED");
        assertThat(again).bodyJson().extractingPath("$.data.details.reason").isEqualTo("ALREADY_REVERSED");

        MvcTestResult ofReversal = reverse(operator, reversal, null);
        assertThat(ofReversal).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(ofReversal)
                .bodyJson()
                .extractingPath("$.data.details.reason")
                .isEqualTo("REVERSAL_LINE");
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(5);
    }

    @Test
    void INV12_뒤_처리가_걸린_장비는_취소할_수_없고_뒤에서부터_취소하면_입고_취소로_끝난다() {
        UUID product = fixtures.product(true);
        MvcTestResult opened = fixtures.open(adjuster, product, location, 1, """
                [{"serialNo":"%s"}]""".formatted(newCode("SN")));
        String opening = read(opened, "$.data.id");
        String equipment = read(opened, "$.data.lines[0].equipment.id");
        MvcTestResult moved =
                fixtures.transfer(operator, today(), product, location, other, 1, "[\"%s\"]".formatted(equipment));
        String transfer = read(moved, "$.data.id");

        MvcTestResult blocked = reverse(adjuster, opening, null);
        assertThat(blocked).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(blocked).bodyJson().extractingPath("$.data.details.reason").isEqualTo("LATER_TRANSACTIONS");
        assertThat(blocked)
                .bodyJson()
                .extractingPath("$.data.details.transactions[0].transactionNo")
                .isEqualTo(read(moved, "$.data.transactionNo"));

        assertThat(reverse(operator, transfer, null)).hasStatus(HttpStatus.CREATED);
        assertThat(equipmentColumn(equipment, "current_location_id")).isEqualTo(location.toString());
        assertThat(reverse(adjuster, opening, null)).hasStatus(HttpStatus.CREATED);
        assertThat(equipmentColumn(equipment, "status")).isEqualTo("RECEIPT_CANCELLED");
        assertThat(equipmentColumn(equipment, "current_location_id")).isNull();
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isZero();
        assertThat(jdbc.sql("""
                        SELECT event_type FROM equipment.equipment_events WHERE equipment_id = :id
                        ORDER BY created_at DESC LIMIT 1
                        """)
                        .param("id", UUID.fromString(equipment))
                        .query(String.class)
                        .single())
                .isEqualTo("REVERSAL");
    }

    @Test
    void INV22_취소하면_장비의_마지막_처리일이_그_처리_전으로_돌아가_더_이른_날짜로_다시_넣는다() {
        UUID product = fixtures.product(true);
        String equipment = read(
                fixtures.open(adjuster, product, location, 1, "[{\"serialNo\":\"%s\"}]".formatted(newCode("SN"))),
                "$.data.lines[0].equipment.id");
        String ids = "[\"%s\"]".formatted(equipment);
        assertThat(fixtures.transfer(operator, today().minusDays(5), product, location, other, 1, ids))
                .hasStatus(HttpStatus.CREATED);
        String wrong = read(fixtures.transfer(operator, today(), product, other, location, 1, ids), "$.data.id");

        assertThat(reverse(operator, wrong, null)).hasStatus(HttpStatus.CREATED);

        assertThat(equipmentColumn(equipment, "last_event_date"))
                .isEqualTo(today().minusDays(5).toString());
        assertThat(fixtures.transfer(operator, today().minusDays(6), product, other, location, 1, ids))
                .hasStatus(HttpStatus.BAD_REQUEST);
        String again =
                read(fixtures.transfer(operator, today().minusDays(3), product, other, location, 1, ids), "$.data.id");

        // 취소한 처리는 건너뛰고 남은 처리 중 마지막 날짜로 돌아간다
        assertThat(reverse(operator, again, null)).hasStatus(HttpStatus.CREATED);
        assertThat(equipmentColumn(equipment, "last_event_date"))
                .isEqualTo(today().minusDays(5).toString());
    }

    @Test
    void INV12_취소하면_재고가_모자라면_막는다() {
        UUID product = fixtures.product(false);
        String opening = read(fixtures.open(adjuster, product, location, 10, null), "$.data.id");
        fixtures.transfer(operator, today(), product, location, other, 8, null);

        MvcTestResult result = reverse(adjuster, opening, null);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("STOCK_INSUFFICIENT");
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(2);
    }

    @Test
    void 입고를_취소하면_발주_처리_수량이_돌아가고_완료된_문서가_확정으로_돌아간다() {
        UUID product = fixtures.product(true);
        UUID document = document("PURCHASE");
        UUID line = line(document, product, 1);
        MvcTestResult received = fixtures.post(
                operator, "/api/v1/delivery/receipt", """
                {"businessDate":"%s","tradeDocumentId":"%s","lines":[{"tradeLineId":"%s","locationId":"%s",
                 "quantity":1,"stockCondition":"AVAILABLE","serials":[{"serialNo":"%s"}]}]}
                """.formatted(today(), document, line, location, newCode("SN")));
        assertThat(received).hasStatus(HttpStatus.CREATED);
        assertThat(documentStatus(document)).isEqualTo("COMPLETED");
        String equipment = read(received, "$.data.lines[0].equipment.id");

        assertThat(reverse(operator, read(received, "$.data.id"), null)).hasStatus(HttpStatus.CREATED);

        assertThat(lineColumn(line, "fulfilled_quantity")).isZero();
        assertThat(documentStatus(document)).isEqualTo("CONFIRMED");
        assertThat(equipmentColumn(equipment, "status")).isEqualTo("RECEIPT_CANCELLED");
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isZero();
    }

    @Test
    void 잔량이_마감된_발주_품목의_입고를_취소하면_되돌린_수량을_마감해_종결을_유지한다() {
        UUID product = fixtures.product(false);
        UUID document = document("PURCHASE");
        UUID line = line(document, product, 10);
        Cookie closer = logins.loginWithPermissions("STOCK_OPERATE", "CLOSING");
        MvcTestResult received =
                fixtures.post(closer, "/api/v1/delivery/receipt", """
                {"businessDate":"%s","tradeDocumentId":"%s","lines":[{"tradeLineId":"%s","locationId":"%s",
                 "quantity":7,"closeRemaining":true,"closeReason":"단종"}]}
                """.formatted(today(), document, line, location));
        assertThat(received).hasStatus(HttpStatus.CREATED);

        assertThat(reverse(operator, read(received, "$.data.id"), null)).hasStatus(HttpStatus.CREATED);

        assertThat(lineColumn(line, "fulfilled_quantity")).isZero();
        assertThat(lineColumn(line, "closed_quantity")).isEqualTo(10);
        assertThat(documentStatus(document)).isEqualTo("COMPLETED");
    }

    @Test
    void 출고는_묶음_전체만_취소하고_장비와_매출_잔량을_되돌리고_납품_회차를_취소한다() {
        UUID product = fixtures.product(true);
        MvcTestResult opened =
                fixtures.open(adjuster, product, location, 2, """
                [{"serialNo":"%s"},{"serialNo":"%s"}]""".formatted(newCode("SN"), newCode("SN")));
        String first = read(opened, "$.data.lines[0].equipment.id");
        String second = read(opened, "$.data.lines[1].equipment.id");
        UUID document = document("SALES");
        UUID line = line(document, product, 2);
        MvcTestResult issued = fixtures.post(
                operator, "/api/v1/delivery/issue", """
                {"businessDate":"%s","tradeDocumentId":"%s","lines":[{"tradeLineId":"%s","locationId":"%s",
                 "quantity":2,"equipmentIds":["%s","%s"]}]}
                """.formatted(today(), document, line, location, first, second));
        assertThat(issued).hasStatus(HttpStatus.CREATED);
        String transaction = read(issued, "$.data.transaction.id");
        String delivery = read(issued, "$.data.delivery.id");

        MvcTestResult partial = reverse(operator, transaction, "\"lineIds\":[\"%s\"]".formatted((String)
                        read(issued, "$.data.transaction.lines[0].id")));
        assertThat(partial).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(partial).bodyJson().extractingPath("$.data.details.reason").isEqualTo("WHOLE_TRANSACTION_ONLY");

        assertThat(reverse(operator, transaction, null)).hasStatus(HttpStatus.CREATED);

        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(2);
        assertThat(lineColumn(line, "fulfilled_quantity")).isZero();
        assertThat(documentStatus(document)).isEqualTo("CONFIRMED");
        assertThat(jdbc.sql("SELECT status FROM delivery.deliveries WHERE id = :id")
                        .param("id", UUID.fromString(delivery))
                        .query(String.class)
                        .single())
                .isEqualTo("CANCELLED");
        assertThat(equipmentColumn(first, "status")).isEqualTo("IN_STOCK");
        assertThat(equipmentColumn(first, "current_location_id")).isEqualTo(location.toString());
        assertThat(equipmentColumn(first, "delivered_partner_id")).isNull();
        assertThat(equipmentColumn(first, "project_id")).isNull();
    }

    @Test
    void 지난_날짜_처리는_7일을_넘으면_기록_정정_권한이_있어야_취소한다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 5, null);
        Cookie corrector = logins.loginWithPermissions("STOCK_OPERATE", "RECORD_CORRECT");
        String transaction = read(
                fixtures.transfer(corrector, today().minusDays(10), product, location, other, 1, null), "$.data.id");

        MvcTestResult tooOld = reverse(operator, transaction, null);
        assertThat(tooOld).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(tooOld).bodyJson().extractingPath("$.code").isEqualTo("BUSINESS_DATE_TOO_OLD");

        MvcTestResult result = reverse(corrector, transaction, null);
        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.businessDate")
                .isEqualTo(today().minusDays(10).toString());
    }

    @Test
    void 초기_재고_취소는_재고_조정_권한이_있어야_하고_취소는_재고_처리_권한이_있어야_한다() {
        UUID product = fixtures.product(false);
        String opening = read(fixtures.open(adjuster, product, location, 3, null), "$.data.id");
        String transfer = read(fixtures.transfer(operator, today(), product, location, other, 1, null), "$.data.id");

        assertThat(reverse(operator, opening, null)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(reverse(logins.loginWithPermissions(), transfer, null)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(reverse(operator, UUID.randomUUID().toString(), null)).hasStatus(HttpStatus.NOT_FOUND);
        MvcTestResult noReason =
                fixtures.post(operator, "/api/v1/inventory/stock-transaction/%s/reversal".formatted(transfer), "{}");
        assertThat(noReason).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(noReason).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("reason");
        MvcTestResult wrongLine = reverse(operator, transfer, "\"lineIds\":[\"%s\"]".formatted(UUID.randomUUID()));
        assertThat(wrongLine)
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("lineIds");
    }

    @Test
    void 같은_중복_요청_키로_다시_보내면_한_번만_취소한다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 5, null);
        String transaction = read(fixtures.transfer(operator, today(), product, location, other, 2, null), "$.data.id");
        UUID key = UUID.randomUUID();
        String uri = "/api/v1/inventory/stock-transaction/%s/reversal".formatted(transaction);

        MvcTestResult first = fixtures.post(operator, uri, key, "{\"reason\":\"잘못 넣음\"}");
        MvcTestResult again = fixtures.post(operator, uri, key, "{\"reason\":\"잘못 넣음\"}");

        assertThat(first).hasStatus(HttpStatus.CREATED);
        assertThat((String) read(again, "$.data.id")).isEqualTo(read(first, "$.data.id"));
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(5);
    }

    @Test
    void INV10_같은_처리를_동시에_취소해도_한_번만_취소된다() throws Exception {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 5, null);
        String transaction = read(fixtures.transfer(operator, today(), product, location, other, 2, null), "$.data.id");
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            for (int i = 0; i < 2; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return reverse(operator, transaction, null).getResponse().getStatus();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : results) {
                statuses.add(f.get());
            }
            assertThat(statuses).containsExactlyInAnyOrder(201, 400);
        }
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(5);
        assertThat(fixtures.balance(product, other, "AVAILABLE")).isZero();
    }

    private MvcTestResult reverse(Cookie session, String transactionId, String extra) {
        return fixtures.post(
                session,
                "/api/v1/inventory/stock-transaction/%s/reversal".formatted(transactionId),
                "{\"reason\":\"잘못 넣음\"%s}".formatted(extra == null ? "" : "," + extra));
    }

    private UUID document(String tradeType) {
        UUID project =
                jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, created_by)
                        VALUES (:code, '취소 시험', uuidv7()) RETURNING id
                        """).param("code", newCode("V-")).query(UUID.class).single();
        return jdbc.sql("""
                        INSERT INTO project.trade_documents
                            (project_id, trade_type, partner_id, document_no, document_date, status, created_by)
                        VALUES (:project, :type, :partner, :no, CURRENT_DATE, 'CONFIRMED', uuidv7()) RETURNING id
                        """)
                .param("project", project)
                .param("type", tradeType)
                .param("partner", fixtures.partner())
                .param("no", newCode("D-"))
                .query(UUID.class)
                .single();
    }

    private UUID line(UUID document, UUID product, int quantity) {
        return jdbc.sql("""
                        INSERT INTO project.trade_lines (document_id, line_no, product_id, quantity, route, created_by)
                        VALUES (:document, 1, :product, :quantity, 'WAREHOUSE', uuidv7()) RETURNING id
                        """)
                .param("document", document)
                .param("product", product)
                .param("quantity", quantity)
                .query(UUID.class)
                .single();
    }

    private int lineColumn(UUID line, String column) {
        return jdbc.sql("SELECT " + column + " FROM project.trade_lines WHERE id = :id")
                .param("id", line)
                .query(Integer.class)
                .single();
    }

    private String documentStatus(UUID document) {
        return jdbc.sql("SELECT status FROM project.trade_documents WHERE id = :id")
                .param("id", document)
                .query(String.class)
                .single();
    }

    private String equipmentColumn(String equipment, String column) {
        return jdbc.sql("SELECT " + column + "::text FROM equipment.equipment WHERE id = :id")
                .param("id", UUID.fromString(equipment))
                .query(String.class)
                .optional()
                .orElse(null);
    }
}
