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

/** 창고 출고 (API 목록 "창고 출고", INV-03·21·23·27·28). {@code STOCK_OPERATE}. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class IssueApiTest {

    private static final String ISSUE = "/api/v1/delivery/issue";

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

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        adjuster = logins.loginWithPermissions("STOCK_ADJUST");
        operator = logins.loginWithPermissions("STOCK_OPERATE");
        location = fixtures.internalLocation();
    }

    @Test
    void 잔량보다_적게_출고하면_정상_재고가_줄고_납품_회차와_처리_묶음이_생긴다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 10, null);
        UUID document = document("SALES", "CONFIRMED");
        UUID line = line(document, 1, product, 8, "WAREHOUSE");

        MvcTestResult result = fixtures.post(operator, ISSUE, """
                {"businessDate":"%s","tradeDocumentId":"%s","place":"본사 3층","referenceNo":"TS-9","note":"1차",
                 "lines":[{"tradeLineId":"%s","locationId":"%s","quantity":5}]}
                """.formatted(today(), document, line, location));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.transaction.transactionType")
                .isEqualTo("ISSUE");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.transaction.source.type")
                .isEqualTo("TRADE_DOCUMENT");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.transaction.source.id")
                .isEqualTo(document.toString());
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.transaction.counterpartyPartner.id")
                .isEqualTo(partnerOf(document).toString());
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.transaction.lines[0].quantityDelta")
                .isEqualTo(-5);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.transaction.lines[0].tradeLineId")
                .isEqualTo(line.toString());
        assertThat((String) read(result, "$.data.delivery.deliveryNo"))
                .matches("DL-%s-\\d{6}".formatted(today().toString().replace("-", "")));
        assertThat(result).bodyJson().extractingPath("$.data.delivery.route").isEqualTo("WAREHOUSE");
        assertThat(result).bodyJson().extractingPath("$.data.delivery.status").isEqualTo("POSTED");
        assertThat(result).bodyJson().extractingPath("$.data.delivery.place").isEqualTo("본사 3층");
        assertThat(result).bodyJson().extractingPath("$.data.delivery.note").isEqualTo("1차");
        assertThat((String) read(result, "$.data.delivery.transactionId"))
                .isEqualTo(read(result, "$.data.transaction.id"));
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.delivery.salesDocument.id")
                .isEqualTo(document.toString());
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.delivery.customer.id")
                .isEqualTo(partnerOf(document).toString());
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.delivery.lines[0].quantity")
                .isEqualTo(5);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.delivery.lines[0].salesLine.lineNo")
                .isEqualTo(1);
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(5);
        assertThat(fulfilled(line)).isEqualTo(5);
        assertThat(status(document)).isEqualTo("CONFIRMED");
    }

    @Test
    void 시리얼_장비는_장비마다_납품_품목이_되고_납품_완료가_된다() {
        UUID product = fixtures.product(true);
        MvcTestResult opened =
                fixtures.open(adjuster, product, location, 2, """
                [{"serialNo":"%s"},{"serialNo":"%s"}]""".formatted(newCode("SN"), newCode("SN")));
        String first = read(opened, "$.data.lines[0].equipment.id");
        String second = read(opened, "$.data.lines[1].equipment.id");
        UUID document = document("SALES", "CONFIRMED");
        UUID line = line(document, 1, product, 2, "WAREHOUSE");

        MvcTestResult result =
                issue(document, line, location, 2, "\"equipmentIds\":[\"%s\",\"%s\"]".formatted(first, second));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.transaction.lines.length()")
                .isEqualTo(2);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.delivery.lines.length()")
                .isEqualTo(2);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.delivery.lines[1].quantity")
                .isEqualTo(1);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.delivery.lines[1].equipment.id")
                .isEqualTo(second);
        MvcTestResult equipment = fixtures.get(operator, "/api/v1/equipment/{id}", first);
        assertThat(equipment).bodyJson().extractingPath("$.data.status").isEqualTo("DELIVERED");
        assertThat(equipment)
                .bodyJson()
                .extractingPath("$.data.currentLocation")
                .isNull();
        assertThat(equipment)
                .bodyJson()
                .extractingPath("$.data.deliveredPartner.id")
                .isEqualTo(partnerOf(document).toString());
        assertThat(equipment)
                .bodyJson()
                .extractingPath("$.data.project.id")
                .isEqualTo(projectOf(document).toString());
        assertThat(equipment)
                .bodyJson()
                .extractingPath("$.data.events[1].eventType")
                .isEqualTo("ISSUE");
        assertThat(equipment)
                .bodyJson()
                .extractingPath("$.data.events[1].toStatus")
                .isEqualTo("DELIVERED");
        assertThat(status(document)).isEqualTo("COMPLETED");
    }

    @Test
    void 장비_이력_줄은_처리_묶음을_가리키고_처리를_취소하면_취소됨으로_보인다() {
        UUID product = fixtures.product(true);
        MvcTestResult opened =
                fixtures.open(adjuster, product, location, 1, "[{\"serialNo\":\"%s\"}]".formatted(newCode("SN")));
        String equipment = read(opened, "$.data.lines[0].equipment.id");
        UUID document = document("SALES", "CONFIRMED");
        MvcTestResult issued = issue(
                document,
                line(document, 1, product, 1, "WAREHOUSE"),
                location,
                1,
                "\"equipmentIds\":[\"%s\"]".formatted(equipment));
        assertThat(issued).hasStatus(HttpStatus.CREATED);
        String issueId = read(issued, "$.data.transaction.id");

        MvcTestResult before = fixtures.get(operator, "/api/v1/equipment/{id}", equipment);
        MvcTestResult reversed = fixtures.post(
                operator,
                "/api/v1/inventory/stock-transaction/%s/reversal".formatted(issueId),
                "{\"reason\":\"잘못 출고\"}");
        assertThat(reversed).hasStatus(HttpStatus.CREATED);
        MvcTestResult after = fixtures.get(operator, "/api/v1/equipment/{id}", equipment);

        assertThat(before)
                .bodyJson()
                .extractingPath("$.data.events[0].transaction.id")
                .isEqualTo(read(opened, "$.data.id"));
        assertThat(before)
                .bodyJson()
                .extractingPath("$.data.events[0].transaction.transactionType")
                .isEqualTo("OPENING");
        assertThat(before)
                .bodyJson()
                .extractingPath("$.data.events[1].transaction.id")
                .isEqualTo(issueId);
        assertThat(before)
                .bodyJson()
                .extractingPath("$.data.events[1].transaction.transactionNo")
                .isEqualTo(read(issued, "$.data.transaction.transactionNo"));
        assertThat(before)
                .bodyJson()
                .extractingPath("$.data.events[1].transaction.transactionType")
                .isEqualTo("ISSUE");
        assertThat(before)
                .bodyJson()
                .extractingPath("$.data.events[1].transaction.reversed")
                .isEqualTo(false);
        assertThat(after)
                .bodyJson()
                .extractingPath("$.data.events[1].transaction.reversed")
                .isEqualTo(true);
        assertThat(after)
                .bodyJson()
                .extractingPath("$.data.events[2].transaction.id")
                .isEqualTo(read(reversed, "$.data.id"));
        assertThat(after)
                .bodyJson()
                .extractingPath("$.data.events[2].transaction.transactionType")
                .isEqualTo("REVERSAL");
        assertThat(after)
                .bodyJson()
                .extractingPath("$.data.events[2].transaction.reversed")
                .isEqualTo(false);
    }

    @Test
    void INV23_시리얼_제품은_수량만큼_장비를_골라야_한다() {
        UUID product = fixtures.product(true);
        MvcTestResult opened =
                fixtures.open(adjuster, product, location, 1, "[{\"serialNo\":\"%s\"}]".formatted(newCode("SN")));
        String equipment = read(opened, "$.data.lines[0].equipment.id");
        UUID document = document("SALES", "CONFIRMED");
        UUID line = line(document, 1, product, 2, "WAREHOUSE");

        MvcTestResult result = issue(document, line, location, 2, "\"equipmentIds\":[\"%s\"]".formatted(equipment));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("SERIAL_COUNT_MISMATCH");
    }

    @Test
    void INV21_다른_위치의_장비는_고를_수_없다() {
        UUID product = fixtures.product(true);
        UUID other = fixtures.internalLocation();
        MvcTestResult opened =
                fixtures.open(adjuster, product, other, 1, "[{\"serialNo\":\"%s\"}]".formatted(newCode("SN")));
        fixtures.open(adjuster, product, location, 1, "[{\"serialNo\":\"%s\"}]".formatted(newCode("SN")));
        String elsewhere = read(opened, "$.data.lines[0].equipment.id");
        UUID document = document("SALES", "CONFIRMED");
        UUID line = line(document, 1, product, 1, "WAREHOUSE");

        MvcTestResult result = issue(document, line, location, 1, "\"equipmentIds\":[\"%s\"]".formatted(elsewhere));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("EQUIPMENT_STATE_INVALID");
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(1);
    }

    @Test
    void INV03_정상_재고가_모자라면_아무것도_남기지_않는다() {
        UUID product = fixtures.product(false);
        fixtures.opening(adjuster, fixtures.cutover(), product, location, "INSPECTION", 5, null);
        fixtures.open(adjuster, product, location, 2, null);
        UUID document = document("SALES", "CONFIRMED");
        UUID line = line(document, 1, product, 5, "WAREHOUSE");

        MvcTestResult result = issue(document, line, location, 3, null);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("STOCK_INSUFFICIENT");
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(2);
        assertThat(fulfilled(line)).isZero();
        assertThat(deliveries(document)).isZero();
    }

    @Test
    void 매출_잔량보다_많이_출고할_수_없다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 10, null);
        UUID document = document("SALES", "CONFIRMED");
        UUID line = line(document, 1, product, 3, "WAREHOUSE");

        MvcTestResult result = issue(document, line, location, 4, null);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("DELIVERY_EXCEEDS_REMAINING");
        assertThat(result).bodyJson().extractingPath("$.data.details.remaining").isEqualTo(3);
        assertThat(result).bodyJson().extractingPath("$.data.details.requested").isEqualTo(4);
    }

    @Test
    void INV27_매입_문서와_직납_품목에서는_출고할_수_없다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 10, null);
        UUID purchase = document("PURCHASE", "CONFIRMED");
        UUID purchaseLine = line(purchase, 1, product, 3, "WAREHOUSE");
        UUID sales = document("SALES", "CONFIRMED");
        UUID direct = line(sales, 1, product, 3, "DIRECT");

        assertThat(issue(purchase, purchaseLine, location, 1, null))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("TRADE_LINE_MISMATCH");
        assertThat(issue(sales, direct, location, 1, null))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("TRADE_LINE_MISMATCH");
    }

    @Test
    void INV28_마감된_품목과_완료된_문서에서는_출고할_수_없고_작성_중인_문서도_안_된다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 10, null);
        UUID document = document("SALES", "CONFIRMED");
        UUID closed = line(document, 1, product, 3, "WAREHOUSE");
        jdbc.sql("UPDATE project.trade_lines SET closed_quantity = 3, closed_at = now() WHERE id = :id")
                .param("id", closed)
                .update();
        UUID completed = document("SALES", "COMPLETED");
        UUID completedLine = line(completed, 1, product, 3, "WAREHOUSE");
        UUID draft = document("SALES", "DRAFT");
        UUID draftLine = line(draft, 1, product, 3, "WAREHOUSE");

        assertThat(issue(document, closed, location, 1, null))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("TRADE_LINE_CLOSED");
        assertThat(issue(completed, completedLine, location, 1, null))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("TRADE_LINE_CLOSED");
        assertThat(issue(draft, draftLine, location, 1, null))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("TRADE_DOCUMENT_STATE_INVALID");
    }

    @Test
    void 자사_창고가_아닌_위치에서는_출고할_수_없다() {
        UUID product = fixtures.product(false);
        UUID document = document("SALES", "CONFIRMED");
        UUID line = line(document, 1, product, 3, "WAREHOUSE");

        MvcTestResult result = issue(document, line, fixtures.externalLocation("REPAIR"), 1, null);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("lines[0].locationId");
    }

    @Test
    void INV03_다른_문서가_같은_재고를_동시에_출고해도_재고가_음수가_되지_않는다() throws Exception {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 5, null);
        UUID one = document("SALES", "CONFIRMED");
        UUID oneLine = line(one, 1, product, 4, "WAREHOUSE");
        UUID two = document("SALES", "CONFIRMED");
        UUID twoLine = line(two, 1, product, 4, "WAREHOUSE");
        CountDownLatch start = new CountDownLatch(1);

        List<Integer> statuses;
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<Integer> first = pool.submit(() -> {
                start.await();
                return issue(one, oneLine, location, 4, null).getResponse().getStatus();
            });
            Future<Integer> second = pool.submit(() -> {
                start.await();
                return issue(two, twoLine, location, 4, null).getResponse().getStatus();
            });
            start.countDown();
            statuses = List.of(first.get(), second.get());
        }

        assertThat(statuses).containsExactlyInAnyOrder(201, 400);
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(1);
        assertThat(deliveries(one) + deliveries(two)).isEqualTo(1);
    }

    @Test
    void 같은_중복_요청_키로_다시_보내면_한_번만_출고한다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 5, null);
        UUID document = document("SALES", "CONFIRMED");
        UUID line = line(document, 1, product, 5, "WAREHOUSE");
        UUID key = UUID.randomUUID();
        String body = body(document, line, location, 2, null);

        MvcTestResult first = fixtures.post(operator, ISSUE, key, body);
        MvcTestResult again = fixtures.post(operator, ISSUE, key, body);

        assertThat(first).hasStatus(HttpStatus.CREATED);
        assertThat((String) read(again, "$.data.delivery.id")).isEqualTo(read(first, "$.data.delivery.id"));
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(3);
        assertThat(deliveries(document)).isEqualTo(1);
    }

    @Test
    void 재고_처리_권한이_있어야_출고한다() {
        UUID document = document("SALES", "CONFIRMED");
        UUID line = line(document, 1, fixtures.product(false), 3, "WAREHOUSE");
        Cookie viewer = logins.loginWithPermissions();

        assertThat(issue(viewer, document, line, location, 1, null)).hasStatus(HttpStatus.FORBIDDEN);
    }

    private MvcTestResult issue(UUID document, UUID line, UUID from, int quantity, String extra) {
        return issue(operator, document, line, from, quantity, extra);
    }

    private MvcTestResult issue(Cookie session, UUID document, UUID line, UUID from, int quantity, String extra) {
        return fixtures.post(session, ISSUE, body(document, line, from, quantity, extra));
    }

    private static String body(UUID document, UUID line, UUID from, int quantity, String extra) {
        return """
                {"businessDate":"%s","tradeDocumentId":"%s","lines":[
                 {"tradeLineId":"%s","locationId":"%s","quantity":%d%s}]}
                """.formatted(today(), document, line, from, quantity, extra == null ? "" : "," + extra);
    }

    private UUID document(String tradeType, String status) {
        UUID project =
                jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, created_by)
                        VALUES (:code, '출고 시험', uuidv7()) RETURNING id
                        """).param("code", newCode("I-")).query(UUID.class).single();
        return jdbc.sql("""
                        INSERT INTO project.trade_documents
                            (project_id, trade_type, partner_id, document_no, document_date, status, created_by)
                        VALUES (:project, :type, :partner, :no, CURRENT_DATE, :status, uuidv7()) RETURNING id
                        """)
                .param("project", project)
                .param("type", tradeType)
                .param("partner", fixtures.partner())
                .param("no", newCode("SO-"))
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

    private UUID partnerOf(UUID document) {
        return jdbc.sql("SELECT partner_id FROM project.trade_documents WHERE id = :id")
                .param("id", document)
                .query(UUID.class)
                .single();
    }

    private UUID projectOf(UUID document) {
        return jdbc.sql("SELECT project_id FROM project.trade_documents WHERE id = :id")
                .param("id", document)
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

    private int deliveries(UUID document) {
        return jdbc.sql("SELECT count(*) FROM delivery.deliveries WHERE sales_document_id = :id")
                .param("id", document)
                .query(Integer.class)
                .single();
    }
}
