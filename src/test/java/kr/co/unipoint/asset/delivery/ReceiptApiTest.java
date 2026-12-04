package kr.co.unipoint.asset.delivery;

import static kr.co.unipoint.asset.support.StockFixtures.newCode;
import static kr.co.unipoint.asset.support.StockFixtures.read;
import static kr.co.unipoint.asset.support.StockFixtures.today;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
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

/** 발주 입고 (API 목록 "발주 입고", 재고 원장 처리 규칙 8절, INV-17·23·26·27·28). {@code STOCK_OPERATE}, 잔량 마감은 {@code CLOSING}도. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ReceiptApiTest {

    private static final String RECEIPT = "/api/v1/delivery/receipt";

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    StockFixtures fixtures;
    TestLogins logins;
    Cookie operator;
    UUID location;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        operator = logins.loginWithPermissions("STOCK_OPERATE");
        fixtures.cutover();
        location = fixtures.internalLocation();
    }

    @Test
    void 잔량보다_적게_입고하면_검수_대기로_들어오고_품목_처리_수량이_오른다() {
        UUID product = fixtures.product(false);
        UUID document = document("PURCHASE", "CONFIRMED");
        UUID line = line(document, 1, product, 10, "WAREHOUSE");

        MvcTestResult result = fixtures.post(operator, RECEIPT, """
                {"businessDate":"%s","tradeDocumentId":"%s","referenceNo":"TS-001","lines":[
                 {"tradeLineId":"%s","locationId":"%s","quantity":7}]}
                """.formatted(today(), document, line, location));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.transactionType").isEqualTo("RECEIPT");
        assertThat(result).bodyJson().extractingPath("$.data.referenceNo").isEqualTo("TS-001");
        assertThat(result).bodyJson().extractingPath("$.data.source.type").isEqualTo("TRADE_DOCUMENT");
        assertThat(result).bodyJson().extractingPath("$.data.source.id").isEqualTo(document.toString());
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].tradeLineId")
                .isEqualTo(line.toString());
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].stockCondition")
                .isEqualTo("INSPECTION");
        assertThat(fixtures.balance(product, location, "INSPECTION")).isEqualTo(7);
        assertThat(fulfilled(line)).isEqualTo(7);
        assertThat(status(document)).isEqualTo("CONFIRMED");
    }

    @Test
    void 모든_품목의_잔량이_0이_되면_문서가_완료된다() {
        UUID document = document("PRE_ORDER", "CONFIRMED");
        UUID first = line(document, 1, fixtures.product(false), 2, "WAREHOUSE");
        UUID second = line(document, 2, fixtures.product(false), 3, "WAREHOUSE");

        MvcTestResult result = fixtures.post(operator, RECEIPT, """
                {"businessDate":"%s","tradeDocumentId":"%s","lines":[
                 {"tradeLineId":"%s","locationId":"%s","stockCondition":"AVAILABLE","quantity":2},
                 {"tradeLineId":"%s","locationId":"%s","quantity":1},
                 {"tradeLineId":"%s","locationId":"%s","quantity":2}]}
                """.formatted(
                        today(), document, first, location, second, location, second, location));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(fulfilled(second)).isEqualTo(3);
        assertThat(status(document)).isEqualTo("COMPLETED");
    }

    @Test
    void 시리얼_제품은_수량만큼_장비를_만들고_모르는_시리얼은_미확인이다() {
        UUID product = fixtures.product(true);
        UUID document = document("PURCHASE", "CONFIRMED");
        UUID line = line(document, 1, product, 5, "WAREHOUSE");
        String serial = newCode("SN");

        MvcTestResult result =
                fixtures.post(operator, RECEIPT, """
                {"businessDate":"%s","tradeDocumentId":"%s","lines":[
                 {"tradeLineId":"%s","locationId":"%s","quantity":2,"serials":[{"serialNo":"%s"},{"serialNo":null}]}]}
                """.formatted(today(), document, line, location, serial));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.lines.length()").isEqualTo(2);
        String unknown = read(result, "$.data.lines[1].equipment.id");
        MvcTestResult equipment = fixtures.get(operator, "/api/v1/equipment/{id}", unknown);
        assertThat(equipment).bodyJson().extractingPath("$.data.serialStatus").isEqualTo("UNKNOWN");
        assertThat(equipment).bodyJson().extractingPath("$.data.status").isEqualTo("INSPECTION");
        assertThat(equipment)
                .bodyJson()
                .extractingPath("$.data.events[0].eventType")
                .isEqualTo("RECEIPT");
    }

    @Test
    void INV23_시리얼_수가_수량과_다르면_막는다() {
        UUID document = document("PURCHASE", "CONFIRMED");
        UUID line = line(document, 1, fixtures.product(true), 5, "WAREHOUSE");

        MvcTestResult result = receive(document, line, 2, "\"serials\":[{\"serialNo\":null}]");

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("SERIAL_COUNT_MISMATCH");
        assertThat(fulfilled(line)).isZero();
    }

    @Test
    void INV17_이미_있는_시리얼은_입고할_수_없다() {
        UUID product = fixtures.product(true);
        String serial = newCode("SN");
        fixtures.open(
                logins.loginWithPermissions("STOCK_ADJUST"),
                product,
                location,
                1,
                "[{\"serialNo\":\"%s\"}]".formatted(serial));
        UUID document = document("PURCHASE", "CONFIRMED");
        UUID line = line(document, 1, product, 1, "WAREHOUSE");

        MvcTestResult result = receive(document, line, 1, "\"serials\":[{\"serialNo\":\"%s\"}]".formatted(serial));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("SERIAL_DUPLICATE");
    }

    @Test
    void INV26_잔량보다_많으면_초과분_처리_방법과_함께_막는다() {
        UUID product = fixtures.product(false);
        UUID document = document("PURCHASE", "CONFIRMED");
        UUID line = line(document, 1, product, 10, "WAREHOUSE");
        assertThat(receive(document, line, 4, null)).hasStatus(HttpStatus.CREATED);

        MvcTestResult result = receive(document, line, 7, null);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("RECEIPT_EXCEEDS_REMAINING");
        assertThat(result).bodyJson().extractingPath("$.data.invariant").isEqualTo("INV-26");
        assertThat(result).bodyJson().extractingPath("$.data.details.remaining").isEqualTo(6);
        assertThat(result).bodyJson().extractingPath("$.data.details.requested").isEqualTo(7);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.details.options")
                .asArray()
                .containsExactly("INCREASE_ORDER", "UNPLANNED_RECEIPT", "REJECT");
        assertThat(fulfilled(line)).isEqualTo(4);
        assertThat(fixtures.balance(product, location, "INSPECTION")).isEqualTo(4);
    }

    @Test
    void INV26_동시에_입고해도_잔량을_넘지_않는다() throws Exception {
        UUID product = fixtures.product(false);
        UUID document = document("PURCHASE", "CONFIRMED");
        UUID line = line(document, 1, product, 10, "WAREHOUSE");
        CountDownLatch start = new CountDownLatch(1);

        List<Integer> statuses;
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<Integer> one = pool.submit(() -> {
                start.await();
                return receive(document, line, 6, null).getResponse().getStatus();
            });
            Future<Integer> two = pool.submit(() -> {
                start.await();
                return receive(document, line, 6, null).getResponse().getStatus();
            });
            start.countDown();
            statuses = List.of(one.get(), two.get());
        }

        assertThat(statuses).containsExactlyInAnyOrder(201, 400);
        assertThat(fulfilled(line)).isEqualTo(6);
        assertThat(fixtures.balance(product, location, "INSPECTION")).isEqualTo(6);
    }

    @Test
    void 잔량_마감은_마감_권한과_사유가_있어야_하고_마감하면_문서가_완료된다() {
        UUID document = document("PURCHASE", "CONFIRMED");
        UUID line = line(document, 1, fixtures.product(false), 10, "WAREHOUSE");
        Cookie closer = logins.loginWithPermissions("STOCK_OPERATE", "CLOSING");

        assertThat(receive(operator, document, line, 7, "\"closeRemaining\":true,\"closeReason\":\"단종\""))
                .hasStatus(HttpStatus.FORBIDDEN);
        MvcTestResult noReason = receive(closer, document, line, 7, "\"closeRemaining\":true");
        assertThat(noReason).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(noReason).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("lines[0].closeReason");

        assertThat(receive(closer, document, line, 7, "\"closeRemaining\":true,\"closeReason\":\"단종\""))
                .hasStatus(HttpStatus.CREATED);
        assertThat(jdbc.sql("SELECT closed_quantity FROM project.trade_lines WHERE id = :id")
                        .param("id", line)
                        .query(Integer.class)
                        .single())
                .isEqualTo(3);
        assertThat(status(document)).isEqualTo("COMPLETED");
    }

    @Test
    void INV28_마감된_품목과_완료된_문서에는_입고할_수_없다() {
        UUID open = document("PURCHASE", "CONFIRMED");
        UUID closedLine = line(open, 1, fixtures.product(false), 10, "WAREHOUSE");
        jdbc.sql("UPDATE project.trade_lines SET closed_quantity = 10, closed_at = now() WHERE id = :id")
                .param("id", closedLine)
                .update();
        MvcTestResult closed = receive(open, closedLine, 1, null);
        assertThat(closed).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(closed).bodyJson().extractingPath("$.code").isEqualTo("TRADE_LINE_CLOSED");

        UUID completed = document("PURCHASE", "COMPLETED");
        MvcTestResult done = receive(completed, line(completed, 1, fixtures.product(false), 1, "WAREHOUSE"), 1, null);
        assertThat(done).bodyJson().extractingPath("$.code").isEqualTo("TRADE_LINE_CLOSED");
    }

    @Test
    void 작성_중인_문서에는_입고할_수_없다() {
        UUID draft = document("PURCHASE", "DRAFT");

        MvcTestResult result = receive(draft, line(draft, 1, fixtures.product(false), 1, "WAREHOUSE"), 1, null);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("TRADE_DOCUMENT_STATE_INVALID");
    }

    @Test
    void INV27_매출_문서와_직납_품목에는_입고할_수_없다() {
        UUID sales = document("SALES", "CONFIRMED");
        MvcTestResult salesResult = receive(sales, line(sales, 1, fixtures.product(false), 1, "WAREHOUSE"), 1, null);
        assertThat(salesResult).bodyJson().extractingPath("$.code").isEqualTo("TRADE_LINE_MISMATCH");

        UUID purchase = document("PURCHASE", "CONFIRMED");
        MvcTestResult direct = receive(purchase, line(purchase, 1, fixtures.product(false), 1, "DIRECT"), 1, null);
        assertThat(direct).bodyJson().extractingPath("$.code").isEqualTo("TRADE_LINE_MISMATCH");
    }

    @Test
    void 다른_문서의_품목은_고를_수_없다() {
        UUID document = document("PURCHASE", "CONFIRMED");
        UUID other = document("PURCHASE", "CONFIRMED");

        MvcTestResult result = receive(document, line(other, 1, fixtures.product(false), 1, "WAREHOUSE"), 1, null);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("lines[0].tradeLineId");
    }

    @Test
    void 재고_처리_권한이_있어야_입고한다() {
        UUID document = document("PURCHASE", "CONFIRMED");
        UUID line = line(document, 1, fixtures.product(false), 1, "WAREHOUSE");

        assertThat(receive(logins.loginWithPermissions("STOCK_ADJUST"), document, line, 1, null))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    private MvcTestResult receive(UUID document, UUID line, int quantity, String extra) {
        return receive(operator, document, line, quantity, extra);
    }

    private MvcTestResult receive(Cookie session, UUID document, UUID line, int quantity, String extra) {
        return fixtures.post(session, RECEIPT, """
                {"businessDate":"%s","tradeDocumentId":"%s","lines":[
                 {"tradeLineId":"%s","locationId":"%s","quantity":%d%s}]}
                """.formatted(
                        today(), document, line, location, quantity, extra == null ? "" : "," + extra));
    }

    private UUID document(String tradeType, String status) {
        UUID project =
                jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, created_by)
                        VALUES (:code, '입고 시험', uuidv7()) RETURNING id
                        """).param("code", newCode("R-")).query(UUID.class).single();
        return jdbc.sql("""
                        INSERT INTO project.trade_documents
                            (project_id, trade_type, partner_id, document_no, document_date, status, created_by)
                        VALUES (:project, :type, :partner, :no, CURRENT_DATE, :status, uuidv7()) RETURNING id
                        """)
                .param("project", project)
                .param("type", tradeType)
                .param("partner", fixtures.partner())
                .param("no", newCode("PO-"))
                .param("status", status)
                .query(UUID.class)
                .single();
    }

    private UUID line(UUID document, int lineNo, UUID product, int quantity, String route) {
        return jdbc.sql("""
                        INSERT INTO project.trade_lines (document_id, line_no, product_id, quantity, route, created_by)
                        VALUES (:document, :lineNo, :product, :quantity, :route, uuidv7()) RETURNING id
                        """)
                .param("document", document)
                .param("lineNo", lineNo)
                .param("product", product)
                .param("quantity", quantity)
                .param("route", route)
                .query(UUID.class)
                .single();
    }

    private int fulfilled(UUID line) {
        return jdbc.sql("SELECT fulfilled_quantity FROM project.trade_lines WHERE id = :id")
                .param("id", line)
                .query(Integer.class)
                .single();
    }

    private String status(UUID document) {
        return jdbc.sql("SELECT status FROM project.trade_documents WHERE id = :id")
                .param("id", document)
                .query(String.class)
                .single();
    }
}
