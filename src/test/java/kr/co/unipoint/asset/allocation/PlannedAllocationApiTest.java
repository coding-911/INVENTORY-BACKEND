package kr.co.unipoint.asset.allocation;

import static kr.co.unipoint.asset.support.StockFixtures.newCode;
import static kr.co.unipoint.asset.support.StockFixtures.read;
import static kr.co.unipoint.asset.support.StockFixtures.today;
import static kr.co.unipoint.asset.support.TestLogins.xsrf;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 발주 예정 배정과 입고·검수 전환, 처리 취소 때 되돌림 (API 목록 "발주 예정 배정", 재고 원장 처리 규칙 #88, INV-66·81). 등록은 {@code
 * STOCK_OPERATE}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PlannedAllocationApiTest {

    private static final String BASE = "/api/v1/allocation";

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
    UUID product;
    UUID project;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        operator = logins.loginWithPermissions("STOCK_OPERATE");
        location = fixtures.internalLocation();
        product = fixtures.product(false);
        project = project();
    }

    @Test
    void 예정_배정은_확정된_매입_창고_품목의_잔량까지만_한다() {
        UUID line = line(document("PURCHASE", "CONFIRMED"), product, 5, "WAREHOUSE");

        MvcTestResult created = plan(project, line, 3);
        MvcTestResult over = plan(project(), line, 3);

        assertThat(created).hasStatus(HttpStatus.CREATED);
        assertThat(created).bodyJson().extractingPath("$.data.sourceType").isEqualTo("PLANNED");
        assertThat(created).bodyJson().extractingPath("$.data.status").isEqualTo("ACTIVE");
        assertThat(created).bodyJson().extractingPath("$.data.ownerType").isNull();
        assertThat(created)
                .bodyJson()
                .extractingPath("$.data.sourceTradeLine.id")
                .isEqualTo(line.toString());
        assertThat(created)
                .bodyJson()
                .extractingPath("$.data.sourceTradeLine.tradeType")
                .isEqualTo("PURCHASE");
        assertThat(created).bodyJson().extractingPath("$.data.product.id").isEqualTo(product.toString());
        assertThat(over).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(over).bodyJson().extractingPath("$.code").isEqualTo("ALLOCATION_EXCEEDS_REMAINING");
        assertThat(over)
                .bodyJson()
                .extractingPath("$.data.details.plannableQuantity")
                .isEqualTo(2);
        assertThat(over).bodyJson().extractingPath("$.data.details.requested").isEqualTo(3);
    }

    @Test
    void 같은_품목에_동시에_예정_배정해도_잔량을_넘지_않는다() throws Exception {
        UUID line = line(document("PURCHASE", "CONFIRMED"), product, 5, "WAREHOUSE");
        UUID other = project();
        CountDownLatch ready = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<Integer> a = pool.submit(() -> {
                ready.await();
                return plan(project, line, 3).getResponse().getStatus();
            });
            Future<Integer> b = pool.submit(() -> {
                ready.await();
                return plan(other, line, 3).getResponse().getStatus();
            });
            ready.countDown();
            assertThat(List.of(a.get(), b.get())).containsExactlyInAnyOrder(201, 400);
        }
        assertThat(remaining(project, "PLANNED") + remaining(other, "PLANNED")).isEqualTo(3);
    }

    @Test
    void 매출_직납_작성_중_품목에는_예정_배정하지_않고_권한이_없으면_403() {
        UUID sales = line(document("SALES", "CONFIRMED"), product, 5, "WAREHOUSE");
        UUID direct = line(document("PURCHASE", "CONFIRMED"), product, 5, "DIRECT");
        UUID draft = line(document("PURCHASE", "DRAFT"), product, 5, "WAREHOUSE");
        UUID ok = line(document("PURCHASE", "CONFIRMED"), product, 5, "WAREHOUSE");
        Cookie viewer = logins.loginWithPermissions("DOCUMENT_MANAGE");

        assertThat(plan(project, sales, 1)).bodyJson().extractingPath("$.code").isEqualTo("TRADE_LINE_MISMATCH");
        assertThat(plan(project, direct, 1)).bodyJson().extractingPath("$.code").isEqualTo("TRADE_LINE_MISMATCH");
        assertThat(plan(project, draft, 1))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("TRADE_DOCUMENT_STATE_INVALID");
        assertThat(plan(project, UUID.randomUUID(), 1)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(fixtures.post(viewer, BASE + "/planned", body(project, ok, 1)))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void 배정_가능_조회에_예정_배정_후보가_목록에_출처별_합계가_나온다() {
        fixtures.open(logins.loginWithPermissions("STOCK_ADJUST"), product, location, 4, null);
        assertThat(fixtures.post(operator, BASE, """
                {"projectId":"%s","productId":"%s","ownerType":"OWN","quantity":1}
                """.formatted(project, product)))
                .hasStatus(HttpStatus.CREATED);
        UUID line = line(document("PURCHASE", "CONFIRMED"), product, 5, "WAREHOUSE");
        assertThat(plan(project, line, 3)).hasStatus(HttpStatus.CREATED);

        MvcTestResult available = fixtures.get(operator, BASE + "/available?productId={id}", product);
        MvcTestResult list = fixtures.get(operator, BASE + "?productId={id}", product);

        assertThat(available)
                .bodyJson()
                .extractingPath("$.data.plannedCandidates[0].tradeLine.id")
                .isEqualTo(line.toString());
        assertThat(available)
                .bodyJson()
                .extractingPath("$.data.plannedCandidates[0].remainingQuantity")
                .isEqualTo(5);
        assertThat(available)
                .bodyJson()
                .extractingPath("$.data.plannedCandidates[0].plannedAllocated")
                .isEqualTo(3);
        assertThat(list).bodyJson().extractingPath("$.data.totalCount").isEqualTo(2);
        assertThat(list)
                .bodyJson()
                .extractingPath("$.data.summary.stockQuantity")
                .isEqualTo(1);
        assertThat(list)
                .bodyJson()
                .extractingPath("$.data.summary.receivedQuantity")
                .isEqualTo(0);
        assertThat(list)
                .bodyJson()
                .extractingPath("$.data.summary.plannedQuantity")
                .isEqualTo(3);
    }

    @Test
    void 정상_입고는_보유로_검수_대기_입고는_입고됨으로_오래된_예정_배정부터_전환한다() {
        UUID document = document("PURCHASE", "CONFIRMED");
        UUID line = line(document, product, 10, "WAREHOUSE");
        String older = read(plan(project, line, 3), "$.data.id");
        UUID other = project();
        String newer = read(plan(other, line, 2), "$.data.id");

        assertThat(receive(operator, document, line, 2, "AVAILABLE", null)).hasStatus(HttpStatus.CREATED);
        MvcTestResult inspection = receive(operator, document, line, 2, "INSPECTION", null);

        assertThat(inspection).hasStatus(HttpStatus.CREATED);
        assertThat(remaining(project, "PLANNED")).isZero();
        assertThat(remaining(project, "STOCK")).isEqualTo(2);
        assertThat(remaining(project, "RECEIVED")).isEqualTo(1);
        assertThat(remaining(other, "PLANNED")).isEqualTo(1);
        assertThat(remaining(other, "RECEIVED")).isEqualTo(1);
        assertThat(fixtures.get(operator, BASE + "/{id}", older))
                .bodyJson()
                .extractingPath("$.data.status")
                .isEqualTo("CONSUMED");
        assertThat(fixtures.get(operator, BASE + "/{id}", newer))
                .bodyJson()
                .extractingPath("$.data.events[1].action")
                .isEqualTo("CONVERT");
        assertThat(fixtures.get(operator, BASE + "/{id}", newer))
                .bodyJson()
                .extractingPath("$.data.events[1].relatedAllocation.sourceType")
                .isEqualTo("RECEIVED");
        assertThat(jdbc.sql("""
                        SELECT count(*) FROM allocation.allocations
                        WHERE product_id = :product AND source_type <> 'PLANNED' AND source_trade_line_id = :line
                        """)
                        .param("product", product)
                        .param("line", line)
                        .query(Integer.class)
                        .single())
                .isEqualTo(3);
    }

    @Test
    void 검수가_정상이면_보유로_바꾸고_불량이면_넘치는_입고됨_배정을_풀고_알린다() {
        UUID document = document("PURCHASE", "CONFIRMED");
        UUID line = line(document, product, 5, "WAREHOUSE");
        assertThat(plan(project, line, 3)).hasStatus(HttpStatus.CREATED);
        assertThat(receive(operator, document, line, 3, "INSPECTION", null)).hasStatus(HttpStatus.CREATED);

        assertThat(inspect(product, "AVAILABLE", 1)).hasStatus(HttpStatus.CREATED);
        MvcTestResult defective = inspect(product, "DEFECTIVE", 1);

        assertThat(defective).hasStatus(HttpStatus.CREATED);
        assertThat(remaining(project, "STOCK")).isEqualTo(1);
        assertThat(remaining(project, "RECEIVED")).isEqualTo(1);
        MvcTestResult detail = fixtures.get(
                operator, "/api/v1/inventory/stock-transaction/{id}", (String) read(defective, "$.data.id"));
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.allocations[0].action")
                .isEqualTo("RELEASE");
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.allocations[0].quantity")
                .isEqualTo(1);
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.allocations[0].project.id")
                .isEqualTo(project.toString());
        assertThat(jdbc.sql("""
                        SELECT count(*) FROM admin.notifications n
                        JOIN allocation.allocations a ON a.id = n.target_id
                        WHERE n.notification_type = 'ALLOCATION_RELEASED' AND a.product_id = :product
                        """).param("product", product).query(Integer.class).single())
                .isEqualTo(1);
    }

    @Test
    void 불량으로_입고하면_예정_배정을_그만큼_푼다() {
        UUID document = document("PURCHASE", "CONFIRMED");
        UUID line = line(document, product, 5, "WAREHOUSE");
        assertThat(plan(project, line, 4)).hasStatus(HttpStatus.CREATED);

        assertThat(receive(operator, document, line, 2, "DEFECTIVE", null)).hasStatus(HttpStatus.CREATED);

        assertThat(remaining(project, "PLANNED")).isEqualTo(2);
        assertThat(remaining(project, "STOCK")).isZero();
    }

    @Test
    void 입고하며_잔량을_마감하면_남은_예정_배정을_풀고_처리_상세에_보인다() {
        UUID document = document("PURCHASE", "CONFIRMED");
        UUID line = line(document, product, 10, "WAREHOUSE");
        assertThat(plan(project, line, 5)).hasStatus(HttpStatus.CREATED);
        Cookie closer = logins.loginWithPermissions("STOCK_OPERATE", "CLOSING");

        MvcTestResult received =
                receive(closer, document, line, 3, "AVAILABLE", "\"closeRemaining\":true,\"closeReason\":\"단종\"");

        assertThat(received).hasStatus(HttpStatus.CREATED);
        assertThat(remaining(project, "STOCK")).isEqualTo(3);
        assertThat(remaining(project, "PLANNED")).isZero();
        MvcTestResult detail = fixtures.get(
                operator, "/api/v1/inventory/stock-transaction/{id}", (String) read(received, "$.data.id"));
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.allocations[?(@.action == 'RELEASE')].quantity")
                .asArray()
                .containsExactly(2);
        // 입고한 3개는 예정 배정에서 보유 배정으로 전환됐다
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.allocations[?(@.action == 'CONVERT')].quantity")
                .asArray()
                .containsExactly(3);
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.allocations[?(@.action == 'CONVERT')].fromSourceType")
                .asArray()
                .containsExactly("PLANNED");
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.allocations[?(@.action == 'CONVERT')].sourceType")
                .asArray()
                .containsExactly("STOCK");
    }

    @Test
    void 입고를_취소하면_전환을_되돌려_예정_배정으로_돌아간다() {
        UUID document = document("PURCHASE", "CONFIRMED");
        UUID line = line(document, product, 5, "WAREHOUSE");
        String planned = read(plan(project, line, 3), "$.data.id");
        MvcTestResult received = receive(operator, document, line, 2, "AVAILABLE", null);
        assertThat(received).hasStatus(HttpStatus.CREATED);

        assertThat(reverse(read(received, "$.data.id"))).hasStatus(HttpStatus.CREATED);

        assertThat(remaining(project, "PLANNED")).isEqualTo(3);
        assertThat(remaining(project, "STOCK")).isZero();
        assertThat(fixtures.get(operator, BASE + "/{id}", planned))
                .bodyJson()
                .extractingPath("$.data.status")
                .isEqualTo("ACTIVE");
    }

    @Test
    void 검수_결과를_취소하면_보유_배정이_입고됨으로_돌아간다() {
        UUID document = document("PURCHASE", "CONFIRMED");
        UUID line = line(document, product, 5, "WAREHOUSE");
        assertThat(plan(project, line, 2)).hasStatus(HttpStatus.CREATED);
        assertThat(receive(operator, document, line, 2, "INSPECTION", null)).hasStatus(HttpStatus.CREATED);
        MvcTestResult inspected = inspect(product, "AVAILABLE", 2);
        assertThat(remaining(project, "STOCK")).isEqualTo(2);

        assertThat(reverse(read(inspected, "$.data.id"))).hasStatus(HttpStatus.CREATED);

        assertThat(remaining(project, "STOCK")).isZero();
        assertThat(remaining(project, "RECEIVED")).isEqualTo(2);
    }

    @Test
    void 출고를_취소하면_진행_중_프로젝트의_소진이_돌아간다() {
        fixtures.open(logins.loginWithPermissions("STOCK_ADJUST"), product, location, 5, null);
        UUID sales = document("SALES", "CONFIRMED");
        UUID line = line(sales, product, 3, "WAREHOUSE");
        UUID owner = projectOf(sales);
        String id = read(fixtures.post(operator, BASE, """
                {"projectId":"%s","productId":"%s","ownerType":"OWN","quantity":3}
                """.formatted(owner, product)), "$.data.id");
        MvcTestResult issued =
                fixtures.post(operator, "/api/v1/delivery/issue", """
                {"businessDate":"%s","tradeDocumentId":"%s","lines":[{"tradeLineId":"%s","locationId":"%s","quantity":2}]}
                """.formatted(today(), sales, line, location));
        assertThat(issued).hasStatus(HttpStatus.CREATED);

        assertThat(reverse(read(issued, "$.data.transaction.id"))).hasStatus(HttpStatus.CREATED);

        MvcTestResult allocation = fixtures.get(operator, BASE + "/{id}", id);
        assertThat(allocation)
                .bodyJson()
                .extractingPath("$.data.consumedQuantity")
                .isEqualTo(0);
        assertThat(allocation)
                .bodyJson()
                .extractingPath("$.data.remainingQuantity")
                .isEqualTo(3);
        assertThat(allocation).bodyJson().extractingPath("$.data.status").isEqualTo("ACTIVE");
    }

    @Test
    void 배정_이력은_그_이력을_만든_처리_묶음을_가리키고_직접_한_이력은_null이다() {
        UUID document = document("PURCHASE", "CONFIRMED");
        UUID purchaseLine = line(document, product, 5, "WAREHOUSE");
        UUID sales = document("SALES", "CONFIRMED");
        UUID salesLine = line(sales, product, 3, "WAREHOUSE");
        UUID owner = projectOf(sales);
        String planned = read(plan(owner, purchaseLine, 3), "$.data.id");
        MvcTestResult received = receive(operator, document, purchaseLine, 3, "AVAILABLE", null);
        assertThat(received).hasStatus(HttpStatus.CREATED);
        String stock = jdbc.sql("""
                        SELECT id::text FROM allocation.allocations
                        WHERE project_id = :project AND product_id = :product AND source_type = 'STOCK'
                        """)
                .param("project", owner)
                .param("product", product)
                .query(String.class)
                .single();
        MvcTestResult issued =
                fixtures.post(operator, "/api/v1/delivery/issue", """
                {"businessDate":"%s","tradeDocumentId":"%s","lines":[{"tradeLineId":"%s","locationId":"%s","quantity":2}]}
                """.formatted(today(), sales, salesLine, location));
        assertThat(issued).hasStatus(HttpStatus.CREATED);
        String issueId = read(issued, "$.data.transaction.id");
        assertThat(reverse(issueId)).hasStatus(HttpStatus.CREATED);

        MvcTestResult plannedDetail = fixtures.get(operator, BASE + "/{id}", planned);
        MvcTestResult stockDetail = fixtures.get(operator, BASE + "/{id}", stock);

        assertThat(plannedDetail)
                .bodyJson()
                .extractingPath("$.data.events[0].action")
                .isEqualTo("ALLOCATE");
        assertThat(plannedDetail)
                .bodyJson()
                .extractingPath("$.data.events[0].transaction")
                .isNull();
        assertThat(plannedDetail)
                .bodyJson()
                .extractingPath("$.data.events[1].action")
                .isEqualTo("CONVERT");
        assertThat(plannedDetail)
                .bodyJson()
                .extractingPath("$.data.events[1].transaction.id")
                .isEqualTo(read(received, "$.data.id"));
        assertThat(plannedDetail)
                .bodyJson()
                .extractingPath("$.data.events[1].transaction.transactionType")
                .isEqualTo("RECEIPT");
        assertThat(stockDetail)
                .bodyJson()
                .extractingPath("$.data.events[1].action")
                .isEqualTo("CONSUME");
        assertThat(stockDetail)
                .bodyJson()
                .extractingPath("$.data.events[1].quantity")
                .isEqualTo(2);
        assertThat(stockDetail)
                .bodyJson()
                .extractingPath("$.data.events[1].transaction.id")
                .isEqualTo(issueId);
        assertThat(stockDetail)
                .bodyJson()
                .extractingPath("$.data.events[1].transaction.transactionNo")
                .isEqualTo(read(issued, "$.data.transaction.transactionNo"));
        assertThat(stockDetail)
                .bodyJson()
                .extractingPath("$.data.events[1].transaction.transactionType")
                .isEqualTo("ISSUE");
        assertThat(stockDetail)
                .bodyJson()
                .extractingPath("$.data.events[2].action")
                .isEqualTo("CONSUME");
        assertThat(stockDetail)
                .bodyJson()
                .extractingPath("$.data.events[2].quantity")
                .isEqualTo(-2);
        assertThat(stockDetail)
                .bodyJson()
                .extractingPath("$.data.events[2].transaction.id")
                .isEqualTo(issueId);
    }

    @Test
    void INV66_활성_배정이_있는_프로젝트는_완료할_수_없다() {
        UUID line = line(document("PURCHASE", "CONFIRMED"), product, 5, "WAREHOUSE");
        assertThat(plan(project, line, 1)).hasStatus(HttpStatus.CREATED);
        Cookie manager = logins.loginWithPermissions("DOCUMENT_MANAGE");

        MvcTestResult result = patch(manager, "/api/v1/project/" + project, "{\"version\":0,\"status\":\"COMPLETED\"}");

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("PROJECT_STATUS_BLOCKED");
        assertThat(result).bodyJson().extractingPath("$.data.details.reason").isEqualTo("ACTIVE_ALLOCATIONS");
    }

    @Test
    void 예정_배정이_걸린_품목은_처리_수량과_예정_배정보다_줄이거나_제품을_바꾸거나_뺄_수_없다() {
        UUID document = document("PURCHASE", "CONFIRMED");
        UUID line = line(document, product, 5, "WAREHOUSE");
        assertThat(plan(project, line, 3)).hasStatus(HttpStatus.CREATED);
        Cookie manager = logins.loginWithPermissions("DOCUMENT_MANAGE");
        String uri = "/api/v1/project/trade-document/" + document;
        String body = """
                {"version":0,"lines":[{"id":"%s","productId":"%s","quantity":%d}]}
                """;

        MvcTestResult reduce = patch(manager, uri, body.formatted(line, product, 2));
        MvcTestResult changed = patch(manager, uri, body.formatted(line, fixtures.product(false), 5));
        MvcTestResult removed = patch(manager, uri, """
                {"version":0,"lines":[{"productId":"%s","quantity":1}]}
                """.formatted(product));
        MvcTestResult fits = patch(manager, uri, body.formatted(line, product, 3));

        assertThat(reduce).bodyJson().extractingPath("$.code").isEqualTo("TRADE_LINE_REDUCE_BLOCKED");
        assertThat(reduce)
                .bodyJson()
                .extractingPath("$.data.details.plannedQuantity")
                .isEqualTo(3);
        assertThat(changed).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("HAS_PLANNED");
        assertThat(removed).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("HAS_PLANNED");
        assertThat(fits).hasStatus(HttpStatus.OK);
    }

    private MvcTestResult plan(UUID projectId, UUID line, int quantity) {
        return fixtures.post(operator, BASE + "/planned", body(projectId, line, quantity));
    }

    private static String body(UUID projectId, UUID line, int quantity) {
        return """
                {"projectId":"%s","sourceTradeLineId":"%s","quantity":%d}
                """.formatted(projectId, line, quantity);
    }

    private MvcTestResult receive(
            Cookie session, UUID document, UUID line, int quantity, String condition, String extra) {
        return fixtures.post(session, "/api/v1/delivery/receipt", """
                {"businessDate":"%s","tradeDocumentId":"%s","lines":[{"tradeLineId":"%s","locationId":"%s",
                 "quantity":%d,"stockCondition":"%s"%s}]}
                """.formatted(
                        today(), document, line, location, quantity, condition, extra == null ? "" : "," + extra));
    }

    private MvcTestResult inspect(UUID productId, String to, int quantity) {
        return fixtures.post(operator, "/api/v1/inventory/inspection-result", """
                {"businessDate":"%s","lines":[{"productId":"%s","locationId":"%s","fromCondition":"INSPECTION",
                 "toCondition":"%s","quantity":%d,"reason":"검수 결과"}]}
                """.formatted(
                        today(), productId, location, to, quantity));
    }

    private MvcTestResult reverse(String transactionId) {
        return fixtures.post(
                operator,
                "/api/v1/inventory/stock-transaction/%s/reversal".formatted(transactionId),
                "{\"reason\":\"잘못 넣음\"}");
    }

    private MvcTestResult patch(Cookie session, String uri, String body) {
        return mvc.patch()
                .uri(uri)
                .cookie(session)
                .with(xsrf())
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    /** 그 프로젝트·이 시험 제품의 활성 배정 남은 수량 합(출처별). */
    private int remaining(UUID projectId, String sourceType) {
        return jdbc.sql("""
                        SELECT COALESCE(SUM(quantity - consumed_quantity), 0)::int FROM allocation.allocations
                        WHERE project_id = :project AND product_id = :product AND source_type = :type
                          AND status = 'ACTIVE'
                        """)
                .param("project", projectId)
                .param("product", product)
                .param("type", sourceType)
                .query(Integer.class)
                .single();
    }

    private UUID project() {
        return jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, status, created_by)
                        VALUES (:code, '예정 배정 시험', 'ACTIVE', uuidv7()) RETURNING id
                        """).param("code", newCode("P-")).query(UUID.class).single();
    }

    private UUID document(String tradeType, String status) {
        return jdbc.sql("""
                        INSERT INTO project.trade_documents
                            (project_id, trade_type, partner_id, document_no, document_date, status, created_by)
                        VALUES (:project, :type, :partner, :no, CURRENT_DATE, :status, uuidv7()) RETURNING id
                        """)
                .param("project", project())
                .param("type", tradeType)
                .param("partner", fixtures.partner())
                .param("no", newCode("PO-"))
                .param("status", status)
                .query(UUID.class)
                .single();
    }

    private UUID line(UUID document, UUID productId, int quantity, String route) {
        return jdbc.sql("""
                        INSERT INTO project.trade_lines (document_id, line_no, product_id, quantity, route, created_by)
                        VALUES (:document, 1, :product, :quantity, :route, uuidv7()) RETURNING id
                        """)
                .param("document", document)
                .param("product", productId)
                .param("quantity", quantity)
                .param("route", route)
                .query(UUID.class)
                .single();
    }

    private UUID projectOf(UUID document) {
        return jdbc.sql("SELECT project_id FROM project.trade_documents WHERE id = :id")
                .param("id", document)
                .query(UUID.class)
                .single();
    }
}
