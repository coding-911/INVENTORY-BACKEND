package kr.co.unipoint.asset.delivery;

import static kr.co.unipoint.asset.support.StockFixtures.newCode;
import static kr.co.unipoint.asset.support.StockFixtures.read;
import static kr.co.unipoint.asset.support.StockFixtures.today;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.util.UUID;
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

/** 납품 현황·회차 상세·현장 직납·직납 회차 취소 (WH-08, INV-26·27·28·34). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DirectDeliveryApiTest {

    private static final String BASE = "/api/v1/delivery";
    private static final String DIRECT = BASE + "/direct";

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    StockFixtures fixtures;
    TestLogins logins;
    Cookie operator;
    Cookie viewer;
    UUID project;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        operator = logins.loginWithPermissions("STOCK_OPERATE");
        viewer = logins.loginWithPermissions();
        project = jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, created_by)
                        VALUES (:code, '직납 시험', uuidv7()) RETURNING id
                        """).param("code", newCode("D-")).query(UUID.class).single();
    }

    @Test
    void 직납은_창고_재고는_그대로_두고_회차와_매출_발주_처리_수량만_바꾼다() {
        UUID product = fixtures.product(false);
        UUID location = fixtures.internalLocation();
        long ledgerBefore = ledgerCount(product);
        UUID sales = document("SALES", "CONFIRMED");
        UUID salesLine = line(sales, 1, product, 5, "DIRECT");
        UUID purchase = document("PURCHASE", "CONFIRMED");
        UUID purchaseLine = line(purchase, 1, product, 5, "DIRECT");

        MvcTestResult result = direct(sales, salesLine, purchaseLine, 3, "");

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.route").isEqualTo("DIRECT");
        assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo("POSTED");
        assertThat(result).bodyJson().extractingPath("$.data.place").isEqualTo("A 현장");
        assertThat(result).bodyJson().extractingPath("$.data.transactionId").isNull();
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.customer.id")
                .isEqualTo(partnerOf(sales).toString());
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].purchaseLine.id")
                .isEqualTo(purchaseLine.toString());
        assertThat(result).bodyJson().extractingPath("$.data.lines[0].quantity").isEqualTo(3);
        assertThat(result).bodyJson().extractingPath("$.data.returns").asArray().isEmpty();
        assertThat(fulfilled(salesLine)).isEqualTo(3);
        assertThat(fulfilled(purchaseLine)).isEqualTo(3);
        assertThat(ledgerCount(product)).isEqualTo(ledgerBefore);
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isZero();

        MvcTestResult list = fixtures.get(viewer, BASE + "?salesDocumentId={id}", sales);
        assertThat(list).hasStatus(HttpStatus.OK);
        assertThat(list).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(list)
                .bodyJson()
                .extractingPath("$.data.items[0].lines[0].quantity")
                .isEqualTo(3);
        assertThat(list)
                .bodyJson()
                .extractingPath("$.data.summary.lines[0].quantity")
                .isEqualTo(5);
        assertThat(list)
                .bodyJson()
                .extractingPath("$.data.summary.lines[0].deliveredQuantity")
                .isEqualTo(3);
        assertThat(list)
                .bodyJson()
                .extractingPath("$.data.summary.lines[0].remainingQuantity")
                .isEqualTo(2);
        assertThat(fixtures.get(viewer, BASE + "?projectId={id}&route=WAREHOUSE", project))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(0);
        assertThat(fixtures.get(viewer, BASE + "?projectId={id}", project))
                .bodyJson()
                .doesNotHavePath("$.data.summary");
    }

    @Test
    void 납품_현황을_제품과_직납에_쓴_매입_문서로_찾는다() {
        UUID first = fixtures.product(false);
        UUID second = fixtures.product(false);
        UUID sales = document("SALES", "CONFIRMED");
        UUID firstSales = line(sales, 1, first, 2, "DIRECT");
        UUID secondSales = line(sales, 2, second, 2, "DIRECT");
        UUID firstPurchase = document("PURCHASE", "CONFIRMED");
        UUID firstPurchaseLine = line(firstPurchase, 1, first, 2, "DIRECT");
        UUID secondPurchaseLine = line(document("PURCHASE", "CONFIRMED"), 1, second, 2, "DIRECT");
        String a = read(direct(sales, firstSales, firstPurchaseLine, 1, ""), "$.data.id");
        String b = read(direct(sales, secondSales, secondPurchaseLine, 1, ""), "$.data.id");

        MvcTestResult byProduct = fixtures.get(viewer, BASE + "?productId={id}", second);
        MvcTestResult byPurchase = fixtures.get(viewer, BASE + "?purchaseDocumentId={id}", firstPurchase);
        MvcTestResult none = fixtures.get(viewer, BASE + "?purchaseDocumentId={id}", sales);

        assertThat(byProduct).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(byProduct).bodyJson().extractingPath("$.data.items[0].id").isEqualTo(b);
        assertThat(byPurchase).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(byPurchase).bodyJson().extractingPath("$.data.items[0].id").isEqualTo(a);
        assertThat(none).bodyJson().extractingPath("$.data.totalCount").isEqualTo(0);
    }

    @Test
    void 시리얼_제품은_장비가_납품_완료로_생기고_장비마다_한_줄이다() {
        UUID product = fixtures.product(true);
        UUID sales = document("SALES", "CONFIRMED");
        UUID salesLine = line(sales, 1, product, 2, "DIRECT");
        UUID purchaseLine = line(document("PURCHASE", "CONFIRMED"), 1, product, 2, "DIRECT");
        String serial = newCode("DS");

        assertThat(direct(sales, salesLine, purchaseLine, 2, "\"serials\":[{\"serialNo\":\"%s\"}]".formatted(serial)))
                .hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("SERIAL_COUNT_MISMATCH");

        MvcTestResult result = direct(
                sales,
                salesLine,
                purchaseLine,
                2,
                "\"serials\":[{\"serialNo\":\"%s\"},{\"serialNo\":null}]".formatted(serial));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.lines").asArray().hasSize(2);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].equipment.serialNo")
                .isEqualTo(serial);
        String equipment = read(result, "$.data.lines[0].equipment.id");
        assertThat(jdbc.sql("""
                        SELECT status || '|' || origin_type || '|' || delivered_partner_id || '|' || project_id
                        FROM equipment.equipment WHERE id = :id
                        """)
                        .param("id", UUID.fromString(equipment))
                        .query(String.class)
                        .single())
                .isEqualTo("DELIVERED|DIRECT_DELIVERY|%s|%s".formatted(partnerOf(sales), project));
        assertThat(jdbc.sql("""
                        SELECT event_type || '|' || source_type || '|' || source_id FROM equipment.equipment_events
                        WHERE equipment_id = :id
                        """)
                        .param("id", UUID.fromString(equipment))
                        .query(String.class)
                        .single())
                .isEqualTo("DIRECT_DELIVERY|DELIVERY|" + read(result, "$.data.id"));
    }

    @Test
    void 매출_발주_잔량을_넘거나_창고_경유이거나_제품이_다르면_막는다() {
        UUID product = fixtures.product(false);
        UUID sales = document("SALES", "CONFIRMED");
        UUID salesLine = line(sales, 1, product, 5, "DIRECT");
        UUID warehouseLine = line(sales, 2, product, 5, "WAREHOUSE");
        UUID purchaseLine = line(document("PURCHASE", "CONFIRMED"), 1, product, 2, "DIRECT");
        UUID otherProduct = line(document("PURCHASE", "CONFIRMED"), 1, fixtures.product(false), 5, "DIRECT");

        MvcTestResult exceeds = direct(sales, salesLine, purchaseLine, 3, "");
        assertThat(exceeds).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(exceeds).bodyJson().extractingPath("$.code").isEqualTo("DELIVERY_EXCEEDS_REMAINING");
        assertThat(exceeds)
                .bodyJson()
                .extractingPath("$.data.details.tradeType")
                .isEqualTo("PURCHASE");
        assertThat(exceeds)
                .bodyJson()
                .extractingPath("$.data.details.remaining")
                .isEqualTo(2);
        assertThat(direct(sales, warehouseLine, purchaseLine, 1, ""))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("TRADE_LINE_MISMATCH");
        assertThat(direct(sales, salesLine, otherProduct, 1, ""))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("TRADE_LINE_MISMATCH");
        assertThat(direct(document("SALES", "DRAFT"), salesLine, purchaseLine, 1, ""))
                .hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(fixtures.post(operator, DIRECT, """
                {"salesDocumentId":"%s","deliveryDate":"%s","lines":[{"salesLineId":"%s","purchaseLineId":"%s","quantity":1}]}
                """.formatted(sales, today().plusDays(1), salesLine, purchaseLine)))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("BUSINESS_DATE_FUTURE");
        assertThat(fulfilled(salesLine)).isZero();
        assertThat(fulfilled(purchaseLine)).isZero();
    }

    @Test
    void 직납은_같은_프로젝트나_스탁_프로젝트의_발주에만_잇는다() {
        UUID product = fixtures.product(false);
        UUID sales = document("SALES", "CONFIRMED");
        UUID salesLine = line(sales, 1, product, 5, "DIRECT");
        UUID other =
                jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, created_by)
                        VALUES (:code, '다른 현장', uuidv7()) RETURNING id
                        """).param("code", newCode("DP-")).query(UUID.class).single();
        UUID stock = jdbc.sql("SELECT id FROM project.projects WHERE project_code = 'STOCK'")
                .query(UUID.class)
                .single();
        UUID otherLine = line(document(other, "PURCHASE", "CONFIRMED"), 1, product, 5, "DIRECT");
        UUID stockLine = line(document(stock, "PRE_ORDER", "CONFIRMED"), 1, product, 5, "DIRECT");

        MvcTestResult otherProject = direct(sales, salesLine, otherLine, 1, "");
        assertThat(otherProject).bodyJson().extractingPath("$.code").isEqualTo("TRADE_LINE_MISMATCH");
        assertThat(otherProject)
                .bodyJson()
                .extractingPath("$.message")
                .isEqualTo("같은 프로젝트나 스탁 프로젝트의 발주만 직납에 연결할 수 있습니다");
        assertThat(direct(sales, salesLine, stockLine, 1, "")).hasStatus(HttpStatus.CREATED);
        assertThat(fulfilled(otherLine)).isZero();
    }

    @Test
    void 취소하면_처리_수량이_돌아가고_장비는_입고_취소가_되어_같은_시리얼로_다시_직납할_수_있다() {
        UUID product = fixtures.product(true);
        UUID sales = document("SALES", "CONFIRMED");
        UUID salesLine = line(sales, 1, product, 1, "DIRECT");
        UUID purchase = document("PURCHASE", "CONFIRMED");
        UUID purchaseLine = line(purchase, 1, product, 1, "DIRECT");
        String serial = newCode("DC");
        String serials = "\"serials\":[{\"serialNo\":\"%s\"}]".formatted(serial);
        MvcTestResult delivered = direct(sales, salesLine, purchaseLine, 1, serials);
        String id = read(delivered, "$.data.id");
        String equipment = read(delivered, "$.data.lines[0].equipment.id");
        assertThat(status(sales)).isEqualTo("COMPLETED");
        assertThat(status(purchase)).isEqualTo("COMPLETED");

        int version = read(delivered, "$.data.version");
        assertThat(cancel(viewer, id, version)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(cancel(operator, id, version + 5)).hasStatus(HttpStatus.CONFLICT);
        MvcTestResult cancelled = cancel(operator, id, version);

        assertThat(cancelled).hasStatus(HttpStatus.OK);
        assertThat(cancelled).bodyJson().extractingPath("$.data.status").isEqualTo("CANCELLED");
        assertThat(cancelled).bodyJson().extractingPath("$.data.cancelReason").isEqualTo("현장 착오");
        assertThat(fulfilled(salesLine)).isZero();
        assertThat(fulfilled(purchaseLine)).isZero();
        assertThat(status(sales)).isEqualTo("CONFIRMED");
        assertThat(status(purchase)).isEqualTo("CONFIRMED");
        assertThat(jdbc.sql("SELECT status FROM equipment.equipment WHERE id = :id")
                        .param("id", UUID.fromString(equipment))
                        .query(String.class)
                        .single())
                .isEqualTo("RECEIPT_CANCELLED");
        assertThat(cancel(operator, id, read(cancelled, "$.data.version")))
                .bodyJson()
                .extractingPath("$.data.details.reason")
                .isEqualTo("ALREADY_REVERSED");
        assertThat(fixtures.get(viewer, BASE + "?salesDocumentId={id}", sales))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(0);
        assertThat(fixtures.get(viewer, BASE + "?salesDocumentId={id}&status=CANCELLED", sales))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(1);

        assertThat(direct(sales, salesLine, purchaseLine, 1, serials)).hasStatus(HttpStatus.CREATED);
    }

    @Test
    void 창고_출고_회차는_직납_취소로_취소하지_않고_처리_묶음으로_찾을_수_있다() {
        Cookie adjuster = logins.loginWithPermissions("STOCK_ADJUST");
        UUID product = fixtures.product(false);
        UUID location = fixtures.internalLocation();
        fixtures.open(adjuster, product, location, 2, null);
        UUID sales = document("SALES", "CONFIRMED");
        UUID line = line(sales, 1, product, 2, "WAREHOUSE");
        MvcTestResult issued = fixtures.post(operator, BASE + "/issue", """
                {"businessDate":"%s","tradeDocumentId":"%s","place":"본사",
                 "lines":[{"tradeLineId":"%s","locationId":"%s","quantity":1}]}
                """.formatted(today(), sales, line, location));
        String id = read(issued, "$.data.delivery.id");

        assertThat(cancel(operator, id, read(issued, "$.data.delivery.version")))
                .bodyJson()
                .extractingPath("$.data.details.reason")
                .isEqualTo("NOT_DIRECT");
        MvcTestResult found =
                fixtures.get(viewer, BASE + "?transactionId={id}", (String) read(issued, "$.data.transaction.id"));
        assertThat(found).bodyJson().extractingPath("$.data.items[0].id").isEqualTo(id);
        assertThat(found).bodyJson().extractingPath("$.data.items[0].place").isEqualTo("본사");
        assertThat(fixtures.get(viewer, BASE + "/{id}", id)).hasStatus(HttpStatus.OK);
        assertThat(fixtures.get(viewer, BASE + "/{id}", UUID.randomUUID())).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void STOCK_OPERATE가_없으면_직납할_수_없다() {
        UUID product = fixtures.product(false);
        UUID sales = document("SALES", "CONFIRMED");
        UUID salesLine = line(sales, 1, product, 1, "DIRECT");
        UUID purchaseLine = line(document("PURCHASE", "CONFIRMED"), 1, product, 1, "DIRECT");

        assertThat(fixtures.post(viewer, DIRECT, body(sales, salesLine, purchaseLine, 1, "")))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    private MvcTestResult direct(UUID sales, UUID salesLine, UUID purchaseLine, int quantity, String serials) {
        return fixtures.post(operator, DIRECT, body(sales, salesLine, purchaseLine, quantity, serials));
    }

    private static String body(UUID sales, UUID salesLine, UUID purchaseLine, int quantity, String serials) {
        return """
                {"salesDocumentId":"%s","deliveryDate":"%s","place":"A 현장",
                 "lines":[{"salesLineId":"%s","purchaseLineId":"%s","quantity":%d%s}]}
                """.formatted(sales, today(), salesLine, purchaseLine, quantity, serials.isEmpty() ? "" : "," + serials);
    }

    private MvcTestResult cancel(Cookie session, String id, int version) {
        return fixtures.post(session, BASE + "/" + id + "/cancel", """
                {"reason":"현장 착오","version":%d}""".formatted(version));
    }

    private UUID document(String tradeType, String status) {
        return document(project, tradeType, status);
    }

    private UUID document(UUID inProject, String tradeType, String status) {
        return jdbc.sql("""
                        INSERT INTO project.trade_documents
                            (project_id, trade_type, partner_id, document_no, document_date, status, created_by)
                        VALUES (:project, :type, :partner, :no, CURRENT_DATE, :status, uuidv7()) RETURNING id
                        """)
                .param("project", inProject)
                .param("type", tradeType)
                .param("partner", fixtures.partner())
                .param("no", newCode("DD-"))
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

    private long ledgerCount(UUID product) {
        return jdbc.sql("SELECT count(*) FROM inventory.ledger_entries WHERE product_id = :p")
                .param("p", product)
                .query(Long.class)
                .single();
    }
}
