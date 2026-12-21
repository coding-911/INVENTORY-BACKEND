package kr.co.unipoint.asset.inventory;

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

/**
 * 폐기 요청과 승인 (API 목록 "폐기 요청", 재고 원장 처리 규칙 5.6, INV-77). 요청은 {@code STOCK_OPERATE}, 승인·반려는 대기함에서 {@code APPROVE}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DisposalApiTest {

    private static final String DISPOSAL = "/api/v1/inventory/disposal";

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
    Cookie approver;
    UUID approverId;
    UUID warehouse;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        adjuster = logins.loginWithPermissions("STOCK_ADJUST");
        operator = logins.loginWithPermissions("STOCK_OPERATE");
        approver = logins.loginWithPermissions("APPROVE");
        approverId = logins.idOf(approver);
        fixtures.cutover();
        warehouse = fixtures.internalLocation();
    }

    @Test
    void 요청하면_승인_대기_묶음과_승인_요청이_생기고_재고는_그대로다() {
        UUID product = fixtures.product(false);
        open(product, "DEFECTIVE", 3, null);

        MvcTestResult result = request(product, warehouse, 2, null);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.transaction.transactionType")
                .isEqualTo("DISPOSAL");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.transaction.status")
                .isEqualTo("DRAFT");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.transaction.reason")
                .isEqualTo("부서짐");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.transaction.lines[0].quantityDelta")
                .isEqualTo(-2);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.transaction.lines[0].stockCondition")
                .isEqualTo("DEFECTIVE");
        assertThat(fixtures.balance(product, warehouse, "DEFECTIVE")).isEqualTo(3);
        MvcTestResult review =
                fixtures.get(approver, "/api/v1/admin/review/{id}", (String) read(result, "$.data.reviewRequestId"));
        assertThat(review).bodyJson().extractingPath("$.data.requestType").isEqualTo("DISPOSAL");
        assertThat(review).bodyJson().extractingPath("$.data.status").isEqualTo("PENDING");
    }

    @Test
    void 승인하면_그날로_반영해_재고가_줄고_장비는_폐기로_끝난다() {
        UUID product = fixtures.product(true);
        String equipment = read(open(product, "DEFECTIVE", 1, serials(1)), "$.data.lines[0].equipment.id");
        MvcTestResult requested = request(product, warehouse, 1, "[\"%s\"]".formatted(equipment));
        String transaction = read(requested, "$.data.transaction.id");

        MvcTestResult approved = decide(read(requested, "$.data.reviewRequestId"), "approve", "\"reason\":\"확인\"");

        assertThat(approved).hasStatus(HttpStatus.OK);
        MvcTestResult detail = fixtures.get(operator, "/api/v1/inventory/stock-transaction/{id}", transaction);
        assertThat(detail).bodyJson().extractingPath("$.data.status").isEqualTo("POSTED");
        assertThat(detail).bodyJson().extractingPath("$.data.businessDate").isEqualTo(today().toString());
        assertThat(detail).bodyJson().extractingPath("$.data.approvedBy.id").isEqualTo(approverId.toString());
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.lines[0].equipment.id")
                .isEqualTo(equipment);
        assertThat(fixtures.balance(product, warehouse, "DEFECTIVE")).isZero();
        MvcTestResult disposed = fixtures.get(operator, "/api/v1/equipment/{id}", equipment);
        assertThat(disposed).bodyJson().extractingPath("$.data.status").isEqualTo("DISPOSED");
        assertThat(disposed).bodyJson().extractingPath("$.data.currentLocation").isNull();
        assertThat(disposed)
                .bodyJson()
                .extractingPath("$.data.events[1].eventType")
                .isEqualTo("DISPOSAL");
    }

    @Test
    void 반려하면_반영_없이_반려로_남고_처리_상세에_반려_사유가_보인다() {
        UUID product = fixtures.product(false);
        open(product, "DEFECTIVE", 1, null);
        MvcTestResult requested = request(product, warehouse, 1, null);
        String review = read(requested, "$.data.reviewRequestId");

        assertThat(decide(review, "reject", "\"reason\":\"고쳐 쓴다\"")).hasStatus(HttpStatus.OK);

        String transactionNo = read(requested, "$.data.transaction.transactionNo");
        MvcTestResult detail = fixtures.get(operator, "/api/v1/inventory/stock-transaction/{id}", (String)
                read(requested, "$.data.transaction.id"));
        assertThat(requested)
                .bodyJson()
                .extractingPath("$.data.transaction.reviews[0].status")
                .isEqualTo("PENDING");
        assertThat(detail).bodyJson().extractingPath("$.data.status").isEqualTo("REJECTED");
        assertThat(detail).bodyJson().extractingPath("$.data.reviews.length()").isEqualTo(1);
        assertThat(detail).bodyJson().extractingPath("$.data.reviews[0].id").isEqualTo(review);
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.reviews[0].requestType")
                .isEqualTo("DISPOSAL");
        assertThat(detail).bodyJson().extractingPath("$.data.reviews[0].kind").isEqualTo("APPROVAL");
        assertThat(detail).bodyJson().extractingPath("$.data.reviews[0].status").isEqualTo("REJECTED");
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.reviews[0].decisionReason")
                .isEqualTo("고쳐 쓴다");
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.reviews[0].decidedBy.id")
                .isEqualTo(approverId.toString());
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.reviews[0].decidedAt")
                .isNotNull();
        MvcTestResult listed =
                fixtures.get(operator, "/api/v1/inventory/stock-transaction?transactionNo={no}", transactionNo);
        assertThat(listed).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(listed).bodyJson().doesNotHavePath("$.data.items[0].reviews");
        assertThat(fixtures.balance(product, warehouse, "DEFECTIVE")).isEqualTo(1);
    }

    @Test
    void 승인할_때_불량_재고가_모자라면_승인도_저장되지_않는다() {
        UUID product = fixtures.product(false);
        open(product, "DEFECTIVE", 1, null);
        MvcTestResult second = request(product, warehouse, 1, null);
        // 승인 대기 요청은 재고를 잡아 두지 않아 다른 처리(수리 보내기)는 그 불량 재고를 옮길 수 있다
        assertThat(fixtures.post(operator, "/api/v1/inventory/repair-out", """
                        {"businessDate":"%s","repairLocationId":"%s","lines":[{"productId":"%s","fromLocationId":"%s",
                         "stockCondition":"DEFECTIVE","quantity":1}]}
                        """.formatted(
                                today(), fixtures.externalLocation("REPAIR"), product, warehouse)))
                .hasStatus(HttpStatus.CREATED);

        MvcTestResult result = decide(read(second, "$.data.reviewRequestId"), "approve", "\"reason\":\"확인\"");

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("STOCK_INSUFFICIENT");
        assertThat(fixtures.get(operator, "/api/v1/inventory/stock-transaction/{id}", (String)
                        read(second, "$.data.transaction.id")))
                .bodyJson()
                .extractingPath("$.data.status")
                .isEqualTo("DRAFT");
    }

    @Test
    void 승인_대기_요청_수량을_뺀_불량_재고까지만_요청한다() {
        UUID product = fixtures.product(false);
        open(product, "DEFECTIVE", 2, null);
        MvcTestResult first = request(product, warehouse, 1, null);

        MvcTestResult over = request(product, warehouse, 2, null);
        assertThat(over).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(over).bodyJson().extractingPath("$.code").isEqualTo("STOCK_INSUFFICIENT");
        assertThat(over).bodyJson().extractingPath("$.data.details.requested").isEqualTo(3);

        assertThat(request(product, warehouse, 1, null)).hasStatus(HttpStatus.CREATED);
        decide(read(first, "$.data.reviewRequestId"), "reject", "\"reason\":\"고쳐 쓴다\"");
        assertThat(request(product, warehouse, 1, null)).hasStatus(HttpStatus.CREATED);
    }

    @Test
    void 승인_대기_요청에_든_장비는_다시_요청할_수_없다() {
        UUID product = fixtures.product(true);
        String equipment = read(open(product, "DEFECTIVE", 1, serials(1)), "$.data.lines[0].equipment.id");
        String ids = "[\"%s\"]".formatted(equipment);
        MvcTestResult first = request(product, warehouse, 1, ids);

        MvcTestResult again = request(product, warehouse, 1, ids);
        assertThat(again).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(again).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("lines[0].equipmentIds");
        assertThat(again).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("DISPOSAL_PENDING");

        decide(read(first, "$.data.reviewRequestId"), "reject", "\"reason\":\"고쳐 쓴다\"");
        assertThat(request(product, warehouse, 1, ids)).hasStatus(HttpStatus.CREATED);
    }

    @Test
    void RL4_요청한_사람이_거두면_거둠으로_남고_묶였던_장비를_다시_요청할_수_있다() {
        UUID product = fixtures.product(true);
        String equipment = read(open(product, "DEFECTIVE", 1, serials(1)), "$.data.lines[0].equipment.id");
        String ids = "[\"%s\"]".formatted(equipment);
        MvcTestResult first = request(product, warehouse, 1, ids);
        String review = read(first, "$.data.reviewRequestId");
        Cookie other = logins.loginWithPermissions("STOCK_OPERATE");

        // 볼 수 없는 남의 요청은 없는 것으로, 승인자는 볼 수 있지만 거둘 수 없다.
        assertThat(withdraw(other, review)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(withdraw(approver, review)).hasStatus(HttpStatus.FORBIDDEN);
        MvcTestResult withdrawn = withdraw(operator, review);

        assertThat(withdrawn).hasStatus(HttpStatus.OK);
        assertThat(withdrawn).bodyJson().extractingPath("$.data.status").isEqualTo("WITHDRAWN");
        MvcTestResult detail = fixtures.get(
                operator, "/api/v1/inventory/stock-transaction/{id}", (String) read(first, "$.data.transaction.id"));
        assertThat(detail).bodyJson().extractingPath("$.data.status").isEqualTo("WITHDRAWN");
        assertThat(detail).bodyJson().extractingPath("$.data.reviews[0].status").isEqualTo("WITHDRAWN");
        assertThat(fixtures.balance(product, warehouse, "DEFECTIVE")).isEqualTo(1);
        // 이미 끝난 요청은 다시 거두거나 승인할 수 없다.
        assertThat(withdraw(operator, review))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("REVIEW_ALREADY_DECIDED");
        assertThat(decide(review, "approve", "\"reason\":\"ok\""))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("REVIEW_ALREADY_DECIDED");
        assertThat(request(product, warehouse, 1, ids)).hasStatus(HttpStatus.CREATED);
    }

    @Test
    void 불량_재고가_아니거나_자사_창고가_아니면_요청할_수_없다() {
        UUID product = fixtures.product(false);
        open(product, "AVAILABLE", 1, null);

        MvcTestResult available = request(product, warehouse, 1, null);
        assertThat(available).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(available).bodyJson().extractingPath("$.code").isEqualTo("STOCK_INSUFFICIENT");

        MvcTestResult external = request(product, fixtures.externalLocation("REPAIR"), 1, null);
        assertThat(external).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(external).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("NOT_INTERNAL");
    }

    @Test
    void 승인_대기_묶음은_취소할_수_없고_폐기는_취소하면_불량_재고로_돌아온다() {
        UUID product = fixtures.product(true);
        String equipment = read(open(product, "DEFECTIVE", 1, serials(1)), "$.data.lines[0].equipment.id");
        MvcTestResult requested = request(product, warehouse, 1, "[\"%s\"]".formatted(equipment));
        String transaction = read(requested, "$.data.transaction.id");

        MvcTestResult draft = reverse(transaction);
        assertThat(draft).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(draft).bodyJson().extractingPath("$.data.details.reason").isEqualTo("NOT_POSTED");

        decide(read(requested, "$.data.reviewRequestId"), "approve", "\"reason\":\"확인\"");
        assertThat(reverse(transaction)).hasStatus(HttpStatus.CREATED);
        assertThat(fixtures.get(operator, "/api/v1/equipment/{id}", equipment))
                .bodyJson()
                .extractingPath("$.data.status")
                .isEqualTo("DEFECTIVE");
        assertThat(fixtures.balance(product, warehouse, "DEFECTIVE")).isEqualTo(1);
    }

    @Test
    void 재고_처리_권한이_있어야_요청한다() {
        Cookie viewer = logins.loginWithPermissions("AUDIT_VIEW");
        UUID product = fixtures.product(false);

        assertThat(fixtures.post(viewer, DISPOSAL, body(product, warehouse, 1, null)))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    private MvcTestResult open(UUID product, String condition, int quantity, String serials) {
        MvcTestResult result =
                fixtures.opening(adjuster, fixtures.cutover(), product, warehouse, condition, quantity, serials);
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return result;
    }

    private MvcTestResult request(UUID product, UUID location, int quantity, String equipmentIds) {
        return fixtures.post(operator, DISPOSAL, body(product, location, quantity, equipmentIds));
    }

    private String body(UUID product, UUID location, int quantity, String equipmentIds) {
        return """
                {"reason":"부서짐","reviewerId":"%s","lines":[{"productId":"%s","locationId":"%s","quantity":%d,
                 "equipmentIds":%s}]}
                """.formatted(approverId, product, location, quantity, equipmentIds);
    }

    private MvcTestResult decide(String review, String action, String reason) {
        return fixtures.post(
                approver, "/api/v1/admin/review/" + review + "/" + action, "{\"version\":0,%s}".formatted(reason));
    }

    private MvcTestResult withdraw(Cookie session, String review) {
        return fixtures.post(session, "/api/v1/admin/review/" + review + "/withdraw", "{\"version\":0}");
    }

    private MvcTestResult reverse(String transactionId) {
        return fixtures.post(
                operator,
                "/api/v1/inventory/stock-transaction/%s/reversal".formatted(transactionId),
                "{\"reason\":\"잘못 폐기\"}");
    }

    private static String serials(int count) {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < count; i++) {
            json.append(i == 0 ? "" : ",")
                    .append("{\"serialNo\":\"")
                    .append(newCode("SN"))
                    .append("\"}");
        }
        return json.append("]").toString();
    }
}
