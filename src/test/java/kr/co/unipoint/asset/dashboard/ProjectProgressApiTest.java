package kr.co.unipoint.asset.dashboard;

import static kr.co.unipoint.asset.support.StockFixtures.newCode;
import static kr.co.unipoint.asset.support.StockFixtures.read;
import static kr.co.unipoint.asset.support.StockFixtures.today;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.Map;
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

/**
 * 프로젝트 진행표 (API 목록 "프로젝트 진행표", U5-1). 확정·완료 문서와 활성 배정만 센다. 모자람 = 창고 경유(남은 납품 − 배정 합) + 직납(남은 직납 − 남은 직납
 * 발주). 프로젝트·제품을 매번 새로 만들어 다른 테스트의 데이터와 섞이지 않는다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ProjectProgressApiTest {

    private static final String PROGRESS = "/api/v1/dashboard/project/{id}/progress";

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
    UUID location;
    UUID product;
    UUID project;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        operator = logins.loginWithPermissions("STOCK_OPERATE");
        viewer = logins.loginWithPermissions();
        fixtures.cutover();
        location = fixtures.internalLocation();
        product = fixtures.product(false);
        project = project();
    }

    @Test
    void 입고했어도_배정하지_않은_수량은_모자람으로_센다() {
        UUID purchase = document(project, "PURCHASE", "CONFIRMED");
        UUID purchaseLine = line(purchase, 1, product, 5, "WAREHOUSE");
        assertThat(receive(purchase, purchaseLine, 3, "AVAILABLE")).hasStatus(HttpStatus.CREATED);
        UUID sales = document(project, "SALES", "CONFIRMED");
        UUID salesLine = line(sales, 1, product, 5, "WAREHOUSE");
        assertThat(allocate(project, product, 3)).hasStatus(HttpStatus.CREATED);
        assertThat(issue(sales, salesLine, 2)).hasStatus(HttpStatus.CREATED);

        MvcTestResult result = progress(viewer, project);

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data.project.id").isEqualTo(project.toString());
        assertThat(result).bodyJson().extractingPath("$.data.project.isStock").isEqualTo(false);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.draftDocumentCount")
                .isEqualTo(0);
        Map<String, Object> item = item(result, product);
        assertThat(value(item, "product.serialManaged")).isEqualTo(false);
        assertThat(number(item, "purchase.ordered")).isEqualTo(5);
        assertThat(number(item, "purchase.received")).isEqualTo(3);
        assertThat(number(item, "purchase.direct")).isZero();
        assertThat(number(item, "purchase.remaining")).isEqualTo(2);
        assertThat(number(item, "sales.ordered")).isEqualTo(5);
        assertThat(number(item, "sales.delivered")).isEqualTo(2);
        assertThat(number(item, "sales.remaining")).isEqualTo(3);
        assertThat(number(item, "allocation.stock")).isEqualTo(1);
        assertThat(number(item, "allocation.received")).isZero();
        assertThat(number(item, "allocation.planned")).isZero();
        assertThat(number(item, "shortage")).isEqualTo(2);
        assertThat(item.get("state")).isEqualTo("SHORT");
        assertThat(document(result, purchase)).containsEntry("quantity", 5).containsEntry("fulfilledQuantity", 3);
        assertThat(document(result, sales)).containsEntry("quantity", 5).containsEntry("fulfilledQuantity", 2);
    }

    @Test
    void 직납은_입고_대신_직납으로_세고_직납_발주가_모자라면_모자람이다() {
        UUID purchase = document(project, "PURCHASE", "CONFIRMED");
        UUID purchaseLine = line(purchase, 1, product, 2, "DIRECT");
        UUID sales = document(project, "SALES", "CONFIRMED");
        UUID salesLine = line(sales, 1, product, 2, "DIRECT");
        UUID unordered = fixtures.product(false);
        line(sales, 2, unordered, 3, "DIRECT");

        Map<String, Object> before = item(progress(viewer, project), product);
        assertThat(direct(sales, salesLine, purchaseLine, 2)).hasStatus(HttpStatus.CREATED);
        MvcTestResult after = progress(viewer, project);

        assertThat(number(before, "shortage")).isZero();
        assertThat(before.get("state")).isEqualTo("IN_PROGRESS");
        Map<String, Object> item = item(after, product);
        assertThat(number(item, "purchase.received")).isZero();
        assertThat(number(item, "purchase.direct")).isEqualTo(2);
        assertThat(number(item, "purchase.remaining")).isZero();
        assertThat(number(item, "sales.delivered")).isEqualTo(2);
        assertThat(number(item, "sales.directDelivered")).isEqualTo(2);
        assertThat(number(item, "sales.remaining")).isZero();
        assertThat(number(item, "sales.directRemaining")).isZero();
        assertThat(item.get("state")).isEqualTo("DONE");
        Map<String, Object> missing = item(after, unordered);
        assertThat(number(missing, "sales.directRemaining")).isEqualTo(3);
        assertThat(number(missing, "shortage")).isEqualTo(3);
        assertThat(missing.get("state")).isEqualTo("SHORT");
    }

    @Test
    void 잔량_마감한_수량은_주문에서_빠지고_납품이_끝나면_남은_발주를_알린다() {
        UUID sales = document(project, "SALES", "CONFIRMED");
        UUID salesLine = line(sales, 1, product, 5, "WAREHOUSE");
        jdbc.sql("UPDATE project.trade_lines SET opening_fulfilled_quantity = 3, closed_quantity = 2 WHERE id = :id")
                .param("id", salesLine)
                .update();
        UUID purchase = document(project, "PRE_ORDER", "CONFIRMED");
        UUID purchaseLine = line(purchase, 1, product, 4, "WAREHOUSE");
        jdbc.sql("UPDATE project.trade_lines SET closed_quantity = 1 WHERE id = :id")
                .param("id", purchaseLine)
                .update();

        MvcTestResult result = progress(viewer, project);

        Map<String, Object> item = item(result, product);
        assertThat(number(item, "sales.ordered")).isEqualTo(3);
        assertThat(number(item, "sales.delivered")).isEqualTo(3);
        assertThat(number(item, "sales.remaining")).isZero();
        assertThat(number(item, "purchase.ordered")).isEqualTo(3);
        assertThat(number(item, "purchase.remaining")).isEqualTo(3);
        assertThat(item.get("state")).isEqualTo("PURCHASE_LEFT");
        assertThat(document(result, sales)).containsEntry("quantity", 3).containsEntry("fulfilledQuantity", 3);
    }

    @Test
    void 작성_중_문서는_수만_세고_취소_삭제_문서는_빠진다() {
        line(document(project, "SALES", "DRAFT"), 1, product, 5, "WAREHOUSE");
        line(document(project, "PURCHASE", "CANCELLED"), 1, product, 5, "WAREHOUSE");
        UUID deleted = document(project, "SALES", "CONFIRMED");
        line(deleted, 1, product, 5, "WAREHOUSE");
        fixtures.set("project.trade_documents", deleted, "deleted_at = now()");
        UUID deletedDraft = document(project, "SALES", "DRAFT");
        fixtures.set("project.trade_documents", deletedDraft, "deleted_at = now()");
        UUID counted = document(project, "SALES", "COMPLETED");
        UUID deletedLine = line(counted, 1, product, 4, "WAREHOUSE");
        fixtures.set("project.trade_lines", deletedLine, "deleted_at = now()");
        line(counted, 2, product, 1, "WAREHOUSE");

        MvcTestResult result = progress(viewer, project);

        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.draftDocumentCount")
                .isEqualTo(1);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.documents")
                .asArray()
                .hasSize(1);
        assertThat(document(result, counted)).containsEntry("quantity", 1);
        assertThat(result).bodyJson().extractingPath("$.data.items").asArray().hasSize(1);
        assertThat(number(item(result, product), "sales.ordered")).isEqualTo(1);
    }

    @Test
    void 처리를_취소하면_숫자가_돌아가고_고객_반품은_납품에서_빠진다() {
        fixtures.open(logins.loginWithPermissions("STOCK_ADJUST"), product, location, 10, null);
        UUID purchase = document(project, "PURCHASE", "CONFIRMED");
        UUID purchaseLine = line(purchase, 1, product, 5, "WAREHOUSE");
        MvcTestResult received = receive(purchase, purchaseLine, 3, "AVAILABLE");
        UUID sales = document(project, "SALES", "CONFIRMED");
        UUID salesLine = line(sales, 1, product, 5, "WAREHOUSE");
        MvcTestResult issued = issue(sales, salesLine, 2);
        assertThat(number(item(progress(viewer, project), product), "purchase.received"))
                .isEqualTo(3);

        assertThat(reverse(read(received, "$.data.id"))).hasStatus(HttpStatus.CREATED);
        assertThat(fixtures.post(operator, "/api/v1/delivery/customer-return", """
                {"businessDate":"%s","locationId":"%s","reason":"초기 불량",
                 "lines":[{"deliveryLineId":"%s","quantity":1}]}
                """.formatted(
                                today(), location, (String) read(issued, "$.data.delivery.lines[0].id"))))
                .hasStatus(HttpStatus.CREATED);

        Map<String, Object> item = item(progress(viewer, project), product);
        assertThat(number(item, "purchase.received")).isZero();
        assertThat(number(item, "purchase.remaining")).isEqualTo(5);
        assertThat(number(item, "sales.delivered")).isEqualTo(1);
        assertThat(number(item, "sales.remaining")).isEqualTo(4);
    }

    @Test
    void 예정에서_검수_대기와_보유로_전환한_배정은_한_번만_센다() {
        UUID purchase = document(project, "PURCHASE", "CONFIRMED");
        UUID purchaseLine = line(purchase, 1, product, 5, "WAREHOUSE");
        line(document(project, "SALES", "CONFIRMED"), 1, product, 3, "WAREHOUSE");
        assertThat(fixtures.post(operator, "/api/v1/allocation/planned", """
                {"projectId":"%s","sourceTradeLineId":"%s","quantity":3}
                """.formatted(project, purchaseLine)))
                .hasStatus(HttpStatus.CREATED);
        Map<String, Object> planned = item(progress(viewer, project), product);

        assertThat(receive(purchase, purchaseLine, 3, "INSPECTION")).hasStatus(HttpStatus.CREATED);
        Map<String, Object> inspecting = item(progress(viewer, project), product);
        assertThat(fixtures.post(
                        operator, "/api/v1/inventory/inspection-result", """
                {"businessDate":"%s","lines":[{"productId":"%s","locationId":"%s","fromCondition":"INSPECTION",
                 "toCondition":"AVAILABLE","quantity":3,"reason":"검수 결과"}]}
                """.formatted(today(), product, location)))
                .hasStatus(HttpStatus.CREATED);
        Map<String, Object> stocked = item(progress(viewer, project), product);

        assertThat(List.of(
                        number(planned, "allocation.planned"),
                        number(planned, "allocation.received"),
                        number(planned, "allocation.stock")))
                .containsExactly(3, 0, 0);
        assertThat(List.of(
                        number(inspecting, "allocation.planned"),
                        number(inspecting, "allocation.received"),
                        number(inspecting, "allocation.stock")))
                .containsExactly(0, 3, 0);
        assertThat(List.of(
                        number(stocked, "allocation.planned"),
                        number(stocked, "allocation.received"),
                        number(stocked, "allocation.stock")))
                .containsExactly(0, 0, 3);
        assertThat(number(stocked, "shortage")).isZero();
        assertThat(stocked.get("state")).isEqualTo("IN_PROGRESS");
    }

    @Test
    void 문서_없이_배정만_있는_제품도_한_줄로_나온다() {
        fixtures.open(logins.loginWithPermissions("STOCK_ADJUST"), product, location, 4, null);
        assertThat(allocate(project, product, 2)).hasStatus(HttpStatus.CREATED);

        MvcTestResult result = progress(viewer, project);

        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.documents")
                .asArray()
                .isEmpty();
        Map<String, Object> item = item(result, product);
        assertThat(number(item, "allocation.stock")).isEqualTo(2);
        assertThat(number(item, "sales.ordered")).isZero();
        assertThat(number(item, "shortage")).isZero();
        assertThat(item.get("state")).isEqualTo("NO_SALES");
    }

    @Test
    void 다른_프로젝트_숫자는_섞이지_않고_없거나_삭제된_프로젝트는_404() {
        UUID other = project();
        line(document(other, "SALES", "CONFIRMED"), 1, product, 7, "WAREHOUSE");
        line(document(project, "SALES", "CONFIRMED"), 1, product, 2, "WAREHOUSE");
        UUID deleted = project();
        fixtures.set("project.projects", deleted, "deleted_at = now()");

        MvcTestResult result = progress(viewer, project);
        MvcTestResult missing = progress(viewer, UUID.randomUUID());

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(number(item(result, product), "sales.ordered")).isEqualTo(2);
        assertThat(number(item(progress(viewer, other), product), "sales.ordered"))
                .isEqualTo(7);
        assertThat(missing).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(missing).bodyJson().extractingPath("$.code").isEqualTo("NOT_FOUND");
        assertThat(progress(viewer, deleted)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(mvc.get().uri(PROGRESS, project).exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void 스탁_프로젝트는_isStock이_참이다() {
        UUID stock = jdbc.sql("SELECT id FROM project.projects WHERE project_code = 'STOCK'")
                .query(UUID.class)
                .single();

        MvcTestResult result = progress(viewer, stock);

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data.project.isStock").isEqualTo(true);
    }

    private MvcTestResult progress(Cookie session, UUID projectId) {
        return fixtures.get(session, PROGRESS, projectId);
    }

    private static Map<String, Object> item(MvcTestResult result, UUID productId) {
        List<Map<String, Object>> items = read(result, "$.data.items[?(@.product.id == '" + productId + "')]");
        assertThat(items).hasSize(1);
        return items.getFirst();
    }

    private static Map<String, Object> document(MvcTestResult result, UUID documentId) {
        List<Map<String, Object>> documents = read(result, "$.data.documents[?(@.id == '" + documentId + "')]");
        assertThat(documents).hasSize(1);
        return documents.getFirst();
    }

    /** 예: {@code value(item, "purchase.received")}. */
    @SuppressWarnings("unchecked")
    private static Object value(Map<String, Object> item, String path) {
        Object current = item;
        for (String key : path.split("\\.")) {
            current = ((Map<String, Object>) current).get(key);
        }
        return current;
    }

    private static int number(Map<String, Object> item, String path) {
        return ((Number) value(item, path)).intValue();
    }

    private MvcTestResult receive(UUID document, UUID line, int quantity, String condition) {
        return fixtures.post(operator, "/api/v1/delivery/receipt", """
                {"businessDate":"%s","tradeDocumentId":"%s","lines":[{"tradeLineId":"%s","locationId":"%s",
                 "quantity":%d,"stockCondition":"%s"}]}
                """.formatted(
                        today(), document, line, location, quantity, condition));
    }

    private MvcTestResult issue(UUID document, UUID line, int quantity) {
        return fixtures.post(
                operator, "/api/v1/delivery/issue", """
                {"businessDate":"%s","tradeDocumentId":"%s","lines":[{"tradeLineId":"%s","locationId":"%s","quantity":%d}]}
                """.formatted(today(), document, line, location, quantity));
    }

    private MvcTestResult direct(UUID sales, UUID salesLine, UUID purchaseLine, int quantity) {
        return fixtures.post(
                operator, "/api/v1/delivery/direct", """
                {"salesDocumentId":"%s","deliveryDate":"%s","place":"A 현장",
                 "lines":[{"salesLineId":"%s","purchaseLineId":"%s","quantity":%d}]}
                """.formatted(sales, today(), salesLine, purchaseLine, quantity));
    }

    private MvcTestResult allocate(UUID projectId, UUID productId, int quantity) {
        return fixtures.post(operator, "/api/v1/allocation", """
                {"projectId":"%s","productId":"%s","ownerType":"OWN","quantity":%d}
                """.formatted(projectId, productId, quantity));
    }

    private MvcTestResult reverse(String transactionId) {
        return fixtures.post(
                operator,
                "/api/v1/inventory/stock-transaction/%s/reversal".formatted(transactionId),
                "{\"reason\":\"잘못 넣음\"}");
    }

    private UUID project() {
        return jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, status, created_by)
                        VALUES (:code, '진행표 시험', 'ACTIVE', uuidv7()) RETURNING id
                        """).param("code", newCode("P-")).query(UUID.class).single();
    }

    private UUID document(UUID projectId, String tradeType, String status) {
        return jdbc.sql("""
                        INSERT INTO project.trade_documents
                            (project_id, trade_type, partner_id, document_no, document_date, status, created_by)
                        VALUES (:project, :type, :partner, :no, CURRENT_DATE, :status, uuidv7()) RETURNING id
                        """)
                .param("project", projectId)
                .param("type", tradeType)
                .param("partner", fixtures.partner())
                .param("no", newCode("PG-"))
                .param("status", status)
                .query(UUID.class)
                .single();
    }

    private UUID line(UUID document, int lineNo, UUID productId, int quantity, String route) {
        return jdbc.sql("""
                        INSERT INTO project.trade_lines (document_id, line_no, product_id, quantity, route, created_by)
                        VALUES (:document, :lineNo, :product, :quantity, :route, uuidv7()) RETURNING id
                        """)
                .param("document", document)
                .param("lineNo", lineNo)
                .param("product", productId)
                .param("quantity", quantity)
                .param("route", route)
                .query(UUID.class)
                .single();
    }
}
