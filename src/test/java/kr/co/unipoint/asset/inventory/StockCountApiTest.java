package kr.co.unipoint.asset.inventory;

import static kr.co.unipoint.asset.support.StockFixtures.read;
import static kr.co.unipoint.asset.support.StockFixtures.today;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.util.List;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 재고 실사 (API 목록 "실사 …" 7행, 재고 원장 처리 규칙 12절·#31·#61·#85, INV-48·49). 준비·시작·입력·제출·취소는 {@code STOCK_OPERATE}, 차이
 * 승인·반려는 대기함({@code APPROVE}).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class StockCountApiTest {

    private static final String BASE = "/api/v1/inventory/stock-count";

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
    UUID operatorId;
    Cookie approver;
    UUID approverId;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        adjuster = logins.loginWithPermissions("STOCK_ADJUST");
        operator = logins.loginWithPermissions("STOCK_OPERATE");
        operatorId = logins.idOf(operator);
        approver = logins.loginWithPermissions("APPROVE");
        approverId = logins.idOf(approver);
        fixtures.cutover();
    }

    @Test
    void INV48_시작하면_범위가_잠기고_차이가_없으면_바로_끝나_잠금이_풀린다() {
        UUID product = fixtures.product(false);
        UUID location = fixtures.internalLocation();
        UUID other = fixtures.internalLocation();
        fixtures.open(adjuster, product, location, 5, null);
        UUID id = prepareAt(location, null, operatorId);

        MvcTestResult started = start(id, 0);
        MvcTestResult blocked = fixtures.transfer(operator, today(), product, location, other, 1, null);
        MvcTestResult overlapping = prepare("""
                {"scopes":[{"productId":"%s"}],"baseDate":"%s","assigneeId":"%s"}
                """.formatted(product, today(), operatorId));

        assertThat(started).hasStatus(HttpStatus.OK);
        assertThat(started).bodyJson().extractingPath("$.data.status").isEqualTo("IN_PROGRESS");
        assertThat(asApprover(id))
                .bodyJson()
                .extractingPath("$.data.lines[0].bookQuantity")
                .isEqualTo(5);
        assertThat(started)
                .bodyJson()
                .extractingPath("$.data.lines[0].countedQuantity")
                .isNull();
        assertThat(blocked).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(blocked).bodyJson().extractingPath("$.code").isEqualTo("STOCK_COUNT_LOCKED");
        assertThat(blocked)
                .bodyJson()
                .extractingPath("$.data.details.countNos[0]")
                .isEqualTo(read(started, "$.data.countNo"));
        assertThat(overlapping).bodyJson().extractingPath("$.code").isEqualTo("STOCK_COUNT_LOCKED");

        String lineId = read(started, "$.data.lines[0].id");
        MvcTestResult entered = enter(id, 1, "[{\"lineId\":\"%s\",\"countedQuantity\":5}]".formatted(lineId));
        MvcTestResult enteredDetail = asApprover(id);
        MvcTestResult submitted = submit(id, 2, null);

        assertThat(entered).hasStatus(HttpStatus.OK);
        assertThat(enteredDetail)
                .bodyJson()
                .extractingPath("$.data.lines[0].difference")
                .isEqualTo(0);
        assertThat(submitted).hasStatus(HttpStatus.OK);
        assertThat(submitted)
                .bodyJson()
                .extractingPath("$.data.stockCount.status")
                .isEqualTo("APPROVED");
        assertThat(submitted)
                .bodyJson()
                .extractingPath("$.data.reviewRequestId")
                .isNull();
        assertThat(submitted)
                .bodyJson()
                .extractingPath("$.data.stockCount.adjustmentTransactionId")
                .isNull();
        assertThat(fixtures.transfer(operator, today(), product, location, other, 1, null))
                .hasStatus(HttpStatus.CREATED);
    }

    @Test
    void INV49_차이를_승인하면_기준일로_실사_조정을_기록한다() {
        UUID product = fixtures.product(false);
        UUID location = fixtures.internalLocation();
        fixtures.open(adjuster, product, location, 5, null);
        UUID id = prepareAt(location, null, operatorId);
        String lineId = read(start(id, 0), "$.data.lines[0].id");
        enter(id, 1, "[{\"lineId\":\"%s\",\"countedQuantity\":3,\"note\":\"파손 2대 폐기 누락\"}]".formatted(lineId));

        MvcTestResult submitted = submit(id, 2, approverId);
        UUID review = UUID.fromString(read(submitted, "$.data.reviewRequestId"));
        MvcTestResult approved = decide(review, "approve", "\"reason\":\"확인\"");
        MvcTestResult detail = fixtures.get(operator, BASE + "/{id}", id);

        assertThat(submitted)
                .bodyJson()
                .extractingPath("$.data.stockCount.status")
                .isEqualTo("REVIEW");
        assertThat(reviewerOf(review)).isEqualTo(approverId);
        assertThat(approved).hasStatus(HttpStatus.OK);
        assertThat(detail).bodyJson().extractingPath("$.data.status").isEqualTo("APPROVED");
        assertThat(detail).bodyJson().extractingPath("$.data.approvedBy.id").isEqualTo(approverId.toString());
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(3);
        String transaction = read(detail, "$.data.adjustmentTransactionId");
        MvcTestResult adjustment = fixtures.get(operator, "/api/v1/inventory/stock-transaction/{id}", transaction);
        assertThat(adjustment)
                .bodyJson()
                .extractingPath("$.data.transactionType")
                .isEqualTo("ADJUSTMENT");
        assertThat(adjustment).bodyJson().extractingPath("$.data.businessDate").isEqualTo(today().toString());
        assertThat(adjustment).bodyJson().extractingPath("$.data.source.type").isEqualTo("STOCK_COUNT");
        assertThat(adjustment).bodyJson().extractingPath("$.data.reasonCode").isEqualTo("COUNT_DIFF");
        assertThat(adjustment)
                .bodyJson()
                .extractingPath("$.data.lines[0].quantityDelta")
                .isEqualTo(-2);
    }

    @Test
    void 시리얼을_대조해_장부에만_있으면_분실_실물에만_있으면_새_장비_분실_장비는_되돌린다() {
        UUID product = fixtures.product(true);
        UUID location = fixtures.internalLocation();
        String a = StockFixtures.newCode("SC-A");
        String b = StockFixtures.newCode("SC-B");
        String c = StockFixtures.newCode("SC-C");
        fixtures.open(
                adjuster, product, location, 3, "[{\"serialNo\":\"%s\"},{\"serialNo\":\"%s\"},{}]".formatted(a, b));
        UUID id = prepareAt(location, product, operatorId);
        MvcTestResult started = start(id, 0);
        String lineId = read(started, "$.data.lines[0].id");

        MvcTestResult entered = enter(
                id,
                1,
                "[{\"lineId\":\"%s\",\"countedQuantity\":4,\"serials\":[\"%s\",\"%s\",\"\",\"\"]}]"
                        .formatted(lineId, a, c));
        MvcTestResult enteredDetail = asApprover(id);
        MvcTestResult submitted = submit(id, 2, approverId);
        decide(UUID.fromString(read(submitted, "$.data.reviewRequestId")), "approve", "\"reason\":\"확인\"");

        assertThat(started)
                .bodyJson()
                .extractingPath("$.data.lines[0].serialManaged")
                .isEqualTo(true);
        assertThat(enteredDetail)
                .bodyJson()
                .extractingPath("$.data.lines[0].difference")
                .isEqualTo(1);
        List<String> results = read(enteredDetail, "$.data.lines[0].serials[*].result");
        assertThat(results).containsExactlyInAnyOrder("MATCHED", "MISSING", "UNEXPECTED", "MATCHED", "UNEXPECTED");
        assertThat(status(product, a)).isEqualTo("IN_STOCK");
        assertThat(status(product, b)).isEqualTo("LOST");
        assertThat(status(product, c)).isEqualTo("IN_STOCK");
        assertThat(unknownInStock(product)).isEqualTo(2);
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(4);
        UUID lostId = equipmentId(product, b);

        UUID again = prepareAt(location, product, operatorId);
        String againLine = read(start(again, 0), "$.data.lines[0].id");
        enter(
                again,
                1,
                "[{\"lineId\":\"%s\",\"countedQuantity\":5,\"serials\":[\"%s\",\"%s\",\"%s\",\"\",\"\"]}]"
                        .formatted(againLine, a, b, c));
        MvcTestResult second = submit(again, 2, approverId);
        decide(UUID.fromString(read(second, "$.data.reviewRequestId")), "approve", "\"reason\":\"찾음\"");

        assertThat(equipmentId(product, b)).isEqualTo(lostId);
        assertThat(status(product, b)).isEqualTo("IN_STOCK");
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(5);
    }

    @Test
    void 반려하면_입력은_두고_다시_세며_요청자는_요청을_담당자는_실사를_가리키는_알림을_받는다() {
        UUID product = fixtures.product(false);
        UUID location = fixtures.internalLocation();
        fixtures.open(adjuster, product, location, 2, null);
        UUID assignee = logins.idOf(logins.loginWithPermissions("STOCK_OPERATE"));
        UUID id = prepareAt(location, null, assignee);
        String lineId = read(start(id, 0), "$.data.lines[0].id");
        enter(id, 1, "[{\"lineId\":\"%s\",\"countedQuantity\":1}]".formatted(lineId));
        UUID review = UUID.fromString(read(submit(id, 2, approverId), "$.data.reviewRequestId"));
        MvcTestResult pending = fixtures.get(operator, BASE + "/{id}", id);
        assertThat(unreadRequestNotifications(review)).isEqualTo(1);

        MvcTestResult rejected = decide(review, "reject", "\"reason\":\"다시 세 주세요\"");
        MvcTestResult detail = fixtures.get(operator, BASE + "/{id}", id);

        assertThat(pending)
                .bodyJson()
                .extractingPath("$.data.reviews[0].status")
                .isEqualTo("PENDING");
        assertThat(pending)
                .bodyJson()
                .extractingPath("$.data.reviews[0].reviewer.id")
                .isEqualTo(approverId.toString());
        assertThat(rejected).hasStatus(HttpStatus.OK);
        assertThat(detail).bodyJson().extractingPath("$.data.status").isEqualTo("IN_PROGRESS");
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.lines[0].countedQuantity")
                .isEqualTo(1);
        assertThat(detail).bodyJson().extractingPath("$.data.reviews.length()").isEqualTo(1);
        assertThat(detail).bodyJson().extractingPath("$.data.reviews[0].id").isEqualTo(review.toString());
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.reviews[0].requestType")
                .isEqualTo("COUNT_DIFFERENCE");
        assertThat(detail).bodyJson().extractingPath("$.data.reviews[0].status").isEqualTo("REJECTED");
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.reviews[0].decisionReason")
                .isEqualTo("다시 세 주세요");
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.reviews[0].decidedBy.id")
                .isEqualTo(approverId.toString());
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.reviews[0].requestedBy.id")
                .isEqualTo(operatorId.toString());
        assertThat(notifications("REVIEW_REJECTED", review, id))
                .containsExactlyInAnyOrder(operatorId + "/REVIEW_REQUEST/" + review, assignee + "/STOCK_COUNT/" + id);
        assertThat(unreadRequestNotifications(review)).isZero();
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(2);
        MvcTestResult listed = fixtures.get(operator, BASE + "?countNo={no}", (String) read(detail, "$.data.countNo"));
        assertThat(listed).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(listed).bodyJson().doesNotHavePath("$.data.items[0].reviews");
    }

    @Test
    void 차이를_승인하면_요청자와_담당자가_실사를_가리키는_승인_알림을_받는다() {
        UUID product = fixtures.product(false);
        UUID location = fixtures.internalLocation();
        fixtures.open(adjuster, product, location, 2, null);
        UUID assignee = logins.idOf(logins.loginWithPermissions("STOCK_OPERATE"));
        UUID id = prepareAt(location, null, assignee);
        String lineId = read(start(id, 0), "$.data.lines[0].id");
        enter(id, 1, "[{\"lineId\":\"%s\",\"countedQuantity\":1}]".formatted(lineId));
        UUID review = UUID.fromString(read(submit(id, 2, approverId), "$.data.reviewRequestId"));

        decide(review, "approve", "\"reason\":\"확인\"");
        MvcTestResult detail = fixtures.get(operator, BASE + "/{id}", id);

        assertThat(notifications("REVIEW_APPROVED", review, id))
                .containsExactlyInAnyOrder(operatorId + "/STOCK_COUNT/" + id, assignee + "/STOCK_COUNT/" + id);
        assertThat(notifications("REVIEW_REJECTED", review, id)).isEmpty();
        assertThat(unreadRequestNotifications(review)).isZero();
        assertThat(detail).bodyJson().extractingPath("$.data.reviews[0].status").isEqualTo("APPROVED");
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.reviews[0].decisionReason")
                .isEqualTo("확인");
    }

    @Test
    void 승인_대기_중_취소하면_승인_요청도_닫힌다() {
        UUID product = fixtures.product(false);
        UUID location = fixtures.internalLocation();
        fixtures.open(adjuster, product, location, 2, null);
        UUID id = prepareAt(location, null, operatorId);
        String lineId = read(start(id, 0), "$.data.lines[0].id");
        enter(id, 1, "[{\"lineId\":\"%s\",\"countedQuantity\":0}]".formatted(lineId));
        UUID review = UUID.fromString(read(submit(id, 2, approverId), "$.data.reviewRequestId"));
        assertThat(unreadRequestNotifications(review)).isEqualTo(1);

        MvcTestResult cancelled = fixtures.post(operator, BASE + "/" + id + "/cancel", """
                {"version":3,"reason":"범위 잘못 잡음"}""");
        MvcTestResult again = fixtures.post(operator, BASE + "/" + id + "/cancel", """
                {"version":4,"reason":"다시"}""");

        assertThat(cancelled).hasStatus(HttpStatus.OK);
        assertThat(cancelled).bodyJson().extractingPath("$.data.status").isEqualTo("CANCELLED");
        assertThat(cancelled)
                .bodyJson()
                .extractingPath("$.data.note")
                .asString()
                .contains("범위 잘못 잡음");
        assertThat(again).bodyJson().extractingPath("$.code").isEqualTo("STOCK_COUNT_STATE_INVALID");
        String row = jdbc.sql("SELECT status || '/' || decision_reason FROM admin.review_requests WHERE id = :id")
                .param("id", review)
                .query(String.class)
                .single();
        assertThat(row).isEqualTo("WITHDRAWN/실사 취소: 범위 잘못 잡음");
        assertThat(unreadRequestNotifications(review)).isZero();
        assertThat(notifications("REVIEW_REJECTED", review, id)).isEmpty();
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(2);
    }

    @Test
    void RL4_요청한_사람이_차이_승인_요청을_거두면_진행_중으로_돌아가_다시_센다() {
        UUID product = fixtures.product(false);
        UUID location = fixtures.internalLocation();
        fixtures.open(adjuster, product, location, 2, null);
        UUID id = prepareAt(location, null, operatorId);
        String lineId = read(start(id, 0), "$.data.lines[0].id");
        enter(id, 1, "[{\"lineId\":\"%s\",\"countedQuantity\":1}]".formatted(lineId));
        UUID review = UUID.fromString(read(submit(id, 2, approverId), "$.data.reviewRequestId"));

        MvcTestResult withdrawn =
                fixtures.post(operator, "/api/v1/admin/review/" + review + "/withdraw", "{\"version\":0}");

        assertThat(withdrawn).hasStatus(HttpStatus.OK);
        MvcTestResult detail = fixtures.get(operator, BASE + "/{id}", id);
        assertThat(detail).bodyJson().extractingPath("$.data.status").isEqualTo("IN_PROGRESS");
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.lines[0].countedQuantity")
                .isEqualTo(1);
        assertThat(detail).bodyJson().extractingPath("$.data.reviews[0].status").isEqualTo("WITHDRAWN");
        assertThat(unreadRequestNotifications(review)).isZero();
        assertThat(notifications("REVIEW_REJECTED", review, id)).isEmpty();
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(2);
    }

    @Test
    void 실사_중_RECORD_CORRECT_예외_처리는_장부를_고치고_그_제품을_다시_세게_한다() {
        UUID product = fixtures.product(false);
        UUID location = fixtures.internalLocation();
        UUID other = fixtures.internalLocation();
        fixtures.open(adjuster, product, location, 5, null);
        UUID id = prepareAt(location, null, operatorId);
        String lineId = read(start(id, 0), "$.data.lines[0].id");
        enter(id, 1, "[{\"lineId\":\"%s\",\"countedQuantity\":4}]".formatted(lineId));
        UUID review = UUID.fromString(read(submit(id, 2, approverId), "$.data.reviewRequestId"));
        Cookie corrector = logins.loginWithPermissions("STOCK_OPERATE", "RECORD_CORRECT");

        MvcTestResult urgent = fixtures.transfer(corrector, today(), product, location, other, 2, null);
        MvcTestResult detail = asApprover(id);

        assertThat(urgent).hasStatus(HttpStatus.CREATED);
        assertThat(detail).bodyJson().extractingPath("$.data.status").isEqualTo("IN_PROGRESS");
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.lines[0].bookQuantity")
                .isEqualTo(3);
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.lines[0].countedQuantity")
                .isNull();
        String status = jdbc.sql("SELECT status FROM admin.review_requests WHERE id = :id")
                .param("id", review)
                .query(String.class)
                .single();
        assertThat(status).isEqualTo("WITHDRAWN");
        assertThat(submit(id, 4, approverId))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("STOCK_COUNT_STATE_INVALID");
    }

    @Test
    void 세는_중에_예외_처리가_있으면_그_전에_센_수량은_버전_충돌로_막는다() {
        UUID product = fixtures.product(false);
        UUID location = fixtures.internalLocation();
        UUID other = fixtures.internalLocation();
        fixtures.open(adjuster, product, location, 5, null);
        UUID id = prepareAt(location, null, operatorId);
        String lineId = read(start(id, 0), "$.data.lines[0].id");
        String countedBefore = "[{\"lineId\":\"%s\",\"countedQuantity\":5}]".formatted(lineId);
        Cookie corrector = logins.loginWithPermissions("STOCK_OPERATE", "RECORD_CORRECT");
        assertThat(fixtures.transfer(corrector, today(), product, location, other, 2, null))
                .hasStatus(HttpStatus.CREATED);

        MvcTestResult stale = enter(id, 1, countedBefore);
        MvcTestResult detail = asApprover(id);

        assertThat(stale).bodyJson().extractingPath("$.code").isEqualTo("VERSION_CONFLICT");
        assertThat(detail).bodyJson().extractingPath("$.data.status").isEqualTo("IN_PROGRESS");
        assertThat(detail).bodyJson().extractingPath("$.data.version").isEqualTo(2);
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.lines[0].bookQuantity")
                .isEqualTo(3);
    }

    @Test
    void OP2_세는_동안_담당자와_승인_권한이_없는_사람에게는_장부를_숨기고_제출하면_보인다() {
        UUID product = fixtures.product(true);
        UUID location = fixtures.internalLocation();
        String a = StockFixtures.newCode("SC-H");
        String b = StockFixtures.newCode("SC-H");
        String c = StockFixtures.newCode("SC-H");
        fixtures.open(adjuster, product, location, 2, "[{\"serialNo\":\"%s\"},{\"serialNo\":\"%s\"}]".formatted(a, b));
        UUID id = prepareAt(location, product, operatorId);
        MvcTestResult started = start(id, 0);
        String lineId = read(started, "$.data.lines[0].id");
        MvcTestResult entered = enter(
                id,
                1,
                "[{\"lineId\":\"%s\",\"countedQuantity\":2,\"serials\":[\"%s\",\"%s\"]}]".formatted(lineId, a, c));
        Cookie viewer = logins.loginWithPermissions("STOCK_OPERATE");
        Cookie approvingAssignee = logins.loginWithPermissions("STOCK_OPERATE", "APPROVE");

        for (MvcTestResult hidden : List.of(
                started,
                entered,
                fixtures.get(operator, BASE + "/{id}", id),
                fixtures.get(viewer, BASE + "/{id}", id))) {
            assertThat(hidden).bodyJson().extractingPath("$.data.bookHidden").isEqualTo(true);
            assertThat(hidden)
                    .bodyJson()
                    .extractingPath("$.data.lines[0].bookQuantity")
                    .isNull();
        }
        assertThat(entered)
                .bodyJson()
                .extractingPath("$.data.lines[0].difference")
                .isNull();
        assertThat(entered)
                .bodyJson()
                .extractingPath("$.data.lines[0].countedQuantity")
                .isEqualTo(2);
        // 넣은 시리얼만 대조 결과 없이 보인다(장부에만 있는 b는 없다).
        List<String> serials = read(entered, "$.data.lines[0].serials[*].serialNo");
        assertThat(serials).containsExactlyInAnyOrder(a, c);
        List<Object> results = read(entered, "$.data.lines[0].serials[*].result");
        assertThat(results).containsOnlyNulls();

        MvcTestResult approverView = asApprover(id);
        assertThat(approverView).bodyJson().extractingPath("$.data.bookHidden").isEqualTo(false);
        assertThat(approverView)
                .bodyJson()
                .extractingPath("$.data.lines[0].bookQuantity")
                .isEqualTo(2);
        List<String> approverSerials = read(approverView, "$.data.lines[0].serials[*].serialNo");
        assertThat(approverSerials).contains(b);

        // 담당자이면 승인 권한이 있어도 숨긴다.
        UUID own = prepareAt(fixtures.internalLocation(), null, logins.idOf(approvingAssignee));
        assertThat(fixtures.get(approvingAssignee, BASE + "/{id}", own))
                .bodyJson()
                .extractingPath("$.data.bookHidden")
                .isEqualTo(true);

        MvcTestResult submitted = submit(id, 2, approverId);
        assertThat(submitted)
                .bodyJson()
                .extractingPath("$.data.stockCount.lines[0].bookQuantity")
                .isEqualTo(2);
        assertThat(submitted)
                .bodyJson()
                .extractingPath("$.data.stockCount.lines[0].difference")
                .isEqualTo(0);
    }

    @Test
    void 장부에_없던_품목을_더하고_시리얼_수와_겹침을_검사한다() {
        UUID product = fixtures.product(true);
        UUID location = fixtures.internalLocation();
        UUID id = prepareAt(location, null, operatorId);
        start(id, 0);
        String serial = StockFixtures.newCode("SC-N");
        String newLine = """
                {"productId":"%s","locationId":"%s","stockCondition":"AVAILABLE","ownerType":"OWN","countedQuantity":%d,
                 "serials":%s}""";

        MvcTestResult mismatch =
                enter(id, 1, "[" + newLine.formatted(product, location, 2, "[\"" + serial + "\"]") + "]");
        MvcTestResult duplicated = enter(
                id,
                1,
                "[" + newLine.formatted(product, location, 2, "[\"%s\",\"%s\"]".formatted(serial, serial)) + "]");
        MvcTestResult outOfScope =
                enter(id, 1, "[" + newLine.formatted(product, fixtures.internalLocation(), 0, "[]") + "]");
        MvcTestResult added = enter(id, 1, "[" + newLine.formatted(product, location, 1, "[\"" + serial + "\"]") + "]");

        assertThat(mismatch).bodyJson().extractingPath("$.code").isEqualTo("SERIAL_COUNT_MISMATCH");
        assertThat(duplicated).bodyJson().extractingPath("$.code").isEqualTo("SERIAL_DUPLICATE");
        assertThat(outOfScope)
                .bodyJson()
                .extractingPath("$.data.errors[0].code")
                .isEqualTo("OUT_OF_SCOPE");
        assertThat(added).hasStatus(HttpStatus.OK);
        MvcTestResult addedDetail = asApprover(id);
        assertThat(addedDetail)
                .bodyJson()
                .extractingPath("$.data.lines[0].bookQuantity")
                .isEqualTo(0);
        assertThat(addedDetail)
                .bodyJson()
                .extractingPath("$.data.lines[0].serials[0].result")
                .isEqualTo("UNEXPECTED");
        assertThat(submit(id, 2, null))
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("reviewerId");
    }

    @Test
    void 준비_검사_범위_기준일_담당자() {
        UUID location = fixtures.internalLocation();

        MvcTestResult empty = prepare("""
                {"scopes":[{}],"baseDate":"%s","assigneeId":"%s"}
                """.formatted(today(), operatorId));
        MvcTestResult external = prepare("""
                {"scopes":[{"locationId":"%s"}],"baseDate":"%s","assigneeId":"%s"}
                """.formatted(fixtures.externalLocation("REPAIR"), today(), operatorId));
        MvcTestResult past = prepare("""
                {"scopes":[{"locationId":"%s"}],"baseDate":"%s","assigneeId":"%s"}
                """.formatted(location, today().minusDays(1), operatorId));
        MvcTestResult noAssignee = prepare("""
                {"scopes":[{"locationId":"%s"}],"baseDate":"%s","assigneeId":"%s"}
                """.formatted(location, today(), UUID.randomUUID()));
        MvcTestResult notOperator = prepare("""
                {"scopes":[{"locationId":"%s"}],"baseDate":"%s","assigneeId":"%s"}
                """.formatted(location, today(), approverId));
        MvcTestResult operators = fixtures.get(approver, "/api/v1/user/stock-operator");
        UUID tomorrow =
                UUID.fromString(read(prepare("""
                        {"scopes":[{"locationId":"%s"}],"baseDate":"%s","assigneeId":"%s"}
                        """.formatted(location, today().plusDays(1), operatorId)), "$.data.id"));
        MvcTestResult early = start(tomorrow, 0);

        assertThat(empty).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("scopes[0]");
        assertThat(external).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("NOT_INTERNAL");
        assertThat(past).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("baseDate");
        assertThat(noAssignee)
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("assigneeId");
        assertThat(notOperator)
                .bodyJson()
                .extractingPath("$.data.errors[0].code")
                .isEqualTo("NOT_STOCK_OPERATOR");
        assertThat(operators).hasStatus(HttpStatus.OK);
        assertThat(read(operators, "$.data[*].id").toString())
                .contains(operatorId.toString())
                .doesNotContain(approverId.toString());
        assertThat(early).bodyJson().extractingPath("$.code").isEqualTo("STOCK_COUNT_STATE_INVALID");
    }

    @Test
    void INV48_창고와_품목군_범위는_고른_그대로_두고_실사_중_생긴_위치와_제품도_잠근다() {
        UUID product = fixtures.product(false);
        UUID category = categoryOf(product);
        UUID sibling = productIn(category);
        UUID location = fixtures.internalLocation();
        UUID warehouse = warehouseOf(location);
        UUID next = locationIn(warehouse);
        UUID outside = fixtures.internalLocation();
        UUID other = fixtures.product(false);
        fixtures.open(adjuster, product, location, 3, null);
        fixtures.open(adjuster, sibling, next, 2, null);
        fixtures.open(adjuster, other, location, 4, null);
        fixtures.open(adjuster, product, outside, 5, null);

        MvcTestResult prepared = prepare("""
                {"scopes":[{"warehouseId":"%s","categoryId":"%s"}],"baseDate":"%s","assigneeId":"%s"}
                """.formatted(warehouse, category, today(), operatorId));
        UUID id = UUID.fromString(read(prepared, "$.data.id"));
        MvcTestResult started = start(id, 0);
        UUID late = productIn(category);
        UUID lateLocation = locationIn(warehouse);
        MvcTestResult lateProduct =
                fixtures.opening(adjuster, fixtures.cutover(), late, location, "AVAILABLE", 1, null);
        MvcTestResult lateLocationMove = fixtures.transfer(operator, today(), product, outside, lateLocation, 1, null);
        MvcTestResult otherCategory = fixtures.transfer(operator, today(), other, location, outside, 1, null);
        MvcTestResult categoryChange = mvc.patch()
                .uri("/api/v1/product/{id}", other)
                .cookie(logins.loginWithPermissions("PRODUCT_MANAGE"))
                .with(TestLogins.xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"categoryId\":\"%s\"}".formatted(category))
                .exchange();

        assertThat(prepared).hasStatus(HttpStatus.CREATED);
        assertThat(prepared)
                .bodyJson()
                .extractingPath("$.data.scopes")
                .asArray()
                .hasSize(1);
        assertThat(prepared)
                .bodyJson()
                .extractingPath("$.data.scopes[0].warehouse.id")
                .isEqualTo(warehouse.toString());
        assertThat(prepared)
                .bodyJson()
                .extractingPath("$.data.scopes[0].category.id")
                .isEqualTo(category.toString());
        assertThat(prepared)
                .bodyJson()
                .extractingPath("$.data.scopes[0].location")
                .isNull();
        assertThat(started).bodyJson().extractingPath("$.data.lines").asArray().hasSize(2);
        assertThat(lateProduct).bodyJson().extractingPath("$.code").isEqualTo("STOCK_COUNT_LOCKED");
        assertThat(lateLocationMove).bodyJson().extractingPath("$.code").isEqualTo("STOCK_COUNT_LOCKED");
        assertThat(otherCategory).hasStatus(HttpStatus.CREATED);
        assertThat(categoryChange).bodyJson().extractingPath("$.code").isEqualTo("STOCK_COUNT_LOCKED");

        MvcTestResult both = prepare("""
                {"scopes":[{"warehouseId":"%s","locationId":"%s"}],"baseDate":"%s","assigneeId":"%s"}
                """.formatted(warehouse, location, today(), operatorId));
        MvcTestResult unknown = prepare("""
                {"scopes":[{"warehouseId":"%s"}],"baseDate":"%s","assigneeId":"%s"}
                """.formatted(UUID.randomUUID(), today(), operatorId));
        MvcTestResult overlapping = prepare("""
                {"scopes":[{"locationId":"%s","productId":"%s"}],"baseDate":"%s","assigneeId":"%s"}
                """.formatted(next, sibling, today(), operatorId));
        MvcTestResult apart = prepare("""
                {"scopes":[{"locationId":"%s","productId":"%s"}],"baseDate":"%s","assigneeId":"%s"}
                """.formatted(location, other, today(), operatorId));

        assertThat(both).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("scopes[0].locationId");
        assertThat(both).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("INVALID");
        assertThat(unknown).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("scopes[0].warehouseId");
        assertThat(overlapping).bodyJson().extractingPath("$.code").isEqualTo("STOCK_COUNT_LOCKED");
        assertThat(apart).hasStatus(HttpStatus.CREATED);
    }

    @Test
    void 실물에만_있는_시리얼이_소유가_다르거나_범위_밖_장비면_받지_않는다() {
        UUID product = fixtures.product(true);
        UUID location = fixtures.internalLocation();
        UUID outside = fixtures.internalLocation();
        UUID partner = fixtures.partner();
        String lost = StockFixtures.newCode("SC-L");
        String away = StockFixtures.newCode("SC-W");
        fixtures.open(adjuster, product, location, 1, "[{\"serialNo\":\"%s\"}]".formatted(lost));
        fixtures.open(adjuster, product, outside, 1, "[{\"serialNo\":\"%s\"}]".formatted(away));
        UUID first = prepareAt(location, product, operatorId);
        String line = read(start(first, 0), "$.data.lines[0].id");
        enter(first, 1, "[{\"lineId\":\"%s\",\"countedQuantity\":0,\"serials\":[]}]".formatted(line));
        decide(
                UUID.fromString(read(submit(first, 2, approverId), "$.data.reviewRequestId")),
                "approve",
                "\"reason\":\"없음\"");
        assertThat(status(product, lost)).isEqualTo("LOST");

        UUID second = prepareAt(location, product, operatorId);
        start(second, 0);
        MvcTestResult otherOwner = enter(second, 1, """
                [{"productId":"%s","locationId":"%s","stockCondition":"AVAILABLE","ownerType":"THIRD_PARTY",
                  "ownerPartnerId":"%s","countedQuantity":1,"serials":["%s"]}]
                """.formatted(product, location, partner, lost));
        MvcTestResult outOfScope = enter(second, 1, """
                [{"productId":"%s","locationId":"%s","stockCondition":"AVAILABLE","ownerType":"OWN",
                  "countedQuantity":1,"serials":["%s"]}]
                """.formatted(product, location, away));
        MvcTestResult found = enter(second, 1, """
                [{"productId":"%s","locationId":"%s","stockCondition":"AVAILABLE","ownerType":"OWN",
                  "countedQuantity":1,"serials":["%s"]}]
                """.formatted(product, location, lost));

        assertThat(otherOwner)
                .bodyJson()
                .extractingPath("$.data.errors[0].code")
                .isEqualTo("OWNER_MISMATCH");
        assertThat(otherOwner)
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("lines[0].serials");
        assertThat(outOfScope)
                .bodyJson()
                .extractingPath("$.data.errors[0].code")
                .isEqualTo("OUT_OF_SCOPE");
        assertThat(found).hasStatus(HttpStatus.OK);
        assertThat(asApprover(second))
                .bodyJson()
                .extractingPath("$.data.lines[0].serials[0].result")
                .isEqualTo("UNEXPECTED");
    }

    @Test
    void 목록은_누구나_보고_STOCK_OPERATE가_없으면_준비할_수_없다() {
        UUID location = fixtures.internalLocation();
        UUID id = prepareAt(location, null, operatorId);
        Cookie viewer = logins.loginWithPermissions();

        MvcTestResult listed = fixtures.get(viewer, BASE + "?locationId={l}&status=PREPARED", location);
        MvcTestResult denied = fixtures.post(viewer, BASE, """
                {"scopes":[{"locationId":"%s"}],"baseDate":"%s","assigneeId":"%s"}
                """.formatted(location, today(), operatorId));

        assertThat(listed).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(listed).bodyJson().extractingPath("$.data.items[0].id").isEqualTo(id.toString());
        assertThat(listed)
                .bodyJson()
                .extractingPath("$.data.items[0].scopes[0].location.id")
                .isEqualTo(location.toString());
        assertThat(listed).bodyJson().extractingPath("$.data.items[0].lines").isNull();
        assertThat(denied).hasStatus(HttpStatus.FORBIDDEN);
    }

    private UUID categoryOf(UUID product) {
        return jdbc.sql("SELECT category_id FROM product.products WHERE id = :id")
                .param("id", product)
                .query(UUID.class)
                .single();
    }

    private UUID productIn(UUID category) {
        return jdbc.sql("""
                        INSERT INTO product.products (item_code, product_name, category_id, serial_managed, created_by)
                        VALUES (:code, :code, :category, false, uuidv7()) RETURNING id
                        """)
                .param("code", StockFixtures.newCode("S"))
                .param("category", category)
                .query(UUID.class)
                .single();
    }

    private UUID warehouseOf(UUID location) {
        return jdbc.sql("SELECT warehouse_id FROM warehouse.locations WHERE id = :id")
                .param("id", location)
                .query(UUID.class)
                .single();
    }

    private UUID locationIn(UUID warehouse) {
        return jdbc.sql("""
                        INSERT INTO warehouse.locations (location_code, location_name, location_type, warehouse_id, created_by)
                        VALUES (:code, :code, 'INTERNAL', :warehouse, uuidv7()) RETURNING id
                        """)
                .param("code", StockFixtures.newCode("L"))
                .param("warehouse", warehouse)
                .query(UUID.class)
                .single();
    }

    /** 승인 권한자(담당자 아님)가 본 상세. 세는 동안에도 장부가 보인다(OP2). */
    private MvcTestResult asApprover(UUID id) {
        return fixtures.get(approver, BASE + "/{id}", id);
    }

    private MvcTestResult prepare(String body) {
        return fixtures.post(operator, BASE, body);
    }

    private UUID prepareAt(UUID location, UUID product, UUID assignee) {
        MvcTestResult result = prepare("""
                {"scopes":[{"locationId":"%s"%s}],"baseDate":"%s","assigneeId":"%s"}
                """.formatted(
                location, product == null ? "" : ",\"productId\":\"%s\"".formatted(product), today(), assignee));
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return UUID.fromString(read(result, "$.data.id"));
    }

    private MvcTestResult start(UUID id, int version) {
        return fixtures.post(operator, BASE + "/" + id + "/start", "{\"version\":%d}".formatted(version));
    }

    private MvcTestResult enter(UUID id, int version, String lines) {
        return mvc.patch()
                .uri(BASE + "/{id}/line", id)
                .cookie(operator)
                .with(TestLogins.xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":%d,\"lines\":%s}".formatted(version, lines))
                .exchange();
    }

    private MvcTestResult submit(UUID id, int version, UUID reviewer) {
        return fixtures.post(
                operator,
                BASE + "/" + id + "/submit",
                "{\"version\":%d%s}"
                        .formatted(version, reviewer == null ? "" : ",\"reviewerId\":\"" + reviewer + "\""));
    }

    private MvcTestResult decide(UUID review, String action, String reason) {
        MvcTestResult result = fixtures.post(
                approver, "/api/v1/admin/review/" + review + "/" + action, "{\"version\":0,%s}".formatted(reason));
        assertThat(result).hasStatus(HttpStatus.OK);
        return result;
    }

    private UUID reviewerOf(UUID review) {
        return jdbc.sql("SELECT reviewer_id FROM admin.review_requests WHERE id = :id")
                .param("id", review)
                .query(UUID.class)
                .single();
    }

    /** 요청이나 실사를 가리키는 알림을 "받는 사람/대상 유형/대상 id"로. */
    private List<String> notifications(String type, UUID review, UUID count) {
        return jdbc.sql("""
                        SELECT recipient_user_id || '/' || target_type || '/' || target_id FROM admin.notifications
                        WHERE notification_type = :type AND target_id IN (:review, :count)
                        """)
                .param("type", type)
                .param("review", review)
                .param("count", count)
                .query(String.class)
                .list();
    }

    private int unreadRequestNotifications(UUID review) {
        return jdbc.sql("""
                        SELECT count(*) FROM admin.notifications
                        WHERE notification_type = 'REVIEW_REQUESTED' AND target_id = :id AND read_at IS NULL
                        """).param("id", review).query(Integer.class).single();
    }

    private String status(UUID product, String serial) {
        return jdbc.sql("SELECT status FROM equipment.equipment WHERE product_id = :p AND serial_no = :s")
                .param("p", product)
                .param("s", serial)
                .query(String.class)
                .single();
    }

    private UUID equipmentId(UUID product, String serial) {
        return jdbc.sql("SELECT id FROM equipment.equipment WHERE product_id = :p AND serial_no = :s")
                .param("p", product)
                .param("s", serial)
                .query(UUID.class)
                .single();
    }

    private int unknownInStock(UUID product) {
        return jdbc.sql("""
                        SELECT count(*) FROM equipment.equipment
                        WHERE product_id = :p AND serial_no IS NULL AND status = 'IN_STOCK'
                        """).param("p", product).query(Integer.class).single();
    }
}
