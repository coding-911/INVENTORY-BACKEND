package kr.co.unipoint.asset.admin;

import static kr.co.unipoint.asset.support.StockFixtures.read;
import static kr.co.unipoint.asset.support.StockFixtures.today;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import kr.co.unipoint.asset.admin.api.ReviewDecided;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.support.StockFixtures;
import kr.co.unipoint.asset.support.TestLogins;
import kr.co.unipoint.asset.support.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 승인·확인 대기함과 알림 (API 목록 "승인·확인 대기함 목록", "승인·확인 요청 상세", "승인", "반려", "확인 (사후 확인)", "내 알림 목록", "알림 읽음 표시",
 * INV-77). 승인 종류 요청은 받는 기능이 아직 없는 종류(동급 모델 정산)로 행을 직접 넣고, 대상 모듈은 {@link TargetModule}로 대신한다. 실사 차이는
 * StockCountApiTest가 본다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, ReviewApiTest.TargetModule.class})
class ReviewApiTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    StockFixtures fixtures;
    TestLogins logins;
    Cookie operator;
    Cookie approver;
    UUID operatorId;
    UUID approverId;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        operator = logins.loginWithPermissions("STOCK_OPERATE");
        approver = logins.loginWithPermissions("APPROVE");
        operatorId = UUID.fromString(read(fixtures.get(operator, "/api/v1/user/me"), "$.data.id"));
        approverId = logins.idOf(approver);
        fixtures.cutover();
    }

    @Test
    void INV77_확인_요청은_확인으로만_끝나고_다시_처리할_수_없다() {
        UUID review = unplannedReceipt();

        MvcTestResult listed = fixtures.get(approver, "/api/v1/admin/review?requestedBy={id}", operatorId);
        MvcTestResult approved = decide(approver, review, "approve", 0, "\"reason\":\"ok\"");
        MvcTestResult confirmed = mvc.post()
                .uri("/api/v1/admin/review/{id}/confirm", review)
                .cookie(approver)
                .with(TestLogins.xsrf())
                .contentType("application/json")
                .content("{\"version\":0,\"note\":\"봤음\"}")
                .exchange();
        MvcTestResult again = decide(approver, review, "reject", 1, "\"reason\":\"no\"");

        assertThat(listed).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(listed).bodyJson().extractingPath("$.data.items[0].kind").isEqualTo("CONFIRM");
        assertThat(listed)
                .bodyJson()
                .extractingPath("$.data.items[0].target.type")
                .isEqualTo("STOCK_TRANSACTION");
        assertThat(approved).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(approved).bodyJson().extractingPath("$.code").isEqualTo("REVIEW_KIND_MISMATCH");
        assertThat(confirmed).hasStatus(HttpStatus.OK);
        assertThat(confirmed).bodyJson().extractingPath("$.data.status").isEqualTo("CONFIRMED");
        assertThat(confirmed).bodyJson().extractingPath("$.data.decisionReason").isEqualTo("봤음");
        assertThat(confirmed).bodyJson().extractingPath("$.data.decidedBy.name").isNotNull();
        assertThat(again).bodyJson().extractingPath("$.code").isEqualTo("REVIEW_KIND_MISMATCH");
        MvcTestResult confirmAgain = mvc.post()
                .uri("/api/v1/admin/review/{id}/confirm", review)
                .cookie(approver)
                .with(TestLogins.xsrf())
                .contentType("application/json")
                .content("{\"version\":1}")
                .exchange();
        assertThat(confirmAgain).bodyJson().extractingPath("$.code").isEqualTo("REVIEW_ALREADY_DECIDED");
        assertThat(fixtures.get(approver, "/api/v1/admin/review?requestedBy={id}", operatorId))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(0);
        assertThat(fixtures.get(approver, "/api/v1/admin/review?requestedBy={id}&status=CONFIRMED", operatorId))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(1);
    }

    @Test
    void 지정한_승인자에게_요청_알림이_가고_다른_APPROVE_권한자도_처리할_수_있다() {
        UUID review = unplannedReceipt();

        MvcTestResult notifications = fixtures.get(approver, "/api/v1/admin/notification?unreadOnly=true");
        MvcTestResult assigned = fixtures.get(approver, "/api/v1/admin/review?assignedToMe=true");
        Cookie other = logins.loginWithPermissions("APPROVE");
        MvcTestResult notAssigned = fixtures.get(other, "/api/v1/admin/review?assignedToMe=true");
        MvcTestResult otherNotifications = fixtures.get(other, "/api/v1/admin/notification");
        MvcTestResult confirmed = mvc.post()
                .uri("/api/v1/admin/review/{id}/confirm", review)
                .cookie(other)
                .with(TestLogins.xsrf())
                .contentType("application/json")
                .content("{\"version\":0}")
                .exchange();

        assertThat(notifications)
                .bodyJson()
                .extractingPath("$.data.items[0].notificationType")
                .isEqualTo("REVIEW_REQUESTED");
        assertThat(notifications)
                .bodyJson()
                .extractingPath("$.data.items[0].title")
                .isEqualTo("확인 요청이 왔습니다");
        assertThat(notifications)
                .bodyJson()
                .extractingPath("$.data.items[0].target.id")
                .isEqualTo(review.toString());
        assertThat(assigned).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(assigned)
                .bodyJson()
                .extractingPath("$.data.items[0].reviewer.id")
                .isEqualTo(approverId.toString());
        assertThat(notAssigned).bodyJson().extractingPath("$.data.totalCount").isEqualTo(0);
        assertThat(otherNotifications)
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(0);
        assertThat(confirmed).hasStatus(HttpStatus.OK);
        assertThat(confirmed).bodyJson().extractingPath("$.data.status").isEqualTo("CONFIRMED");
    }

    @Test
    void 승인자는_APPROVE_권한이_있는_사용_중인_계정이어야_한다() throws Exception {
        Cookie stopped = logins.loginWithPermissions("APPROVE");
        UUID stoppedId = logins.idOf(stopped);
        jdbc.sql("UPDATE auth.users SET is_active = false WHERE id = :id")
                .param("id", stoppedId)
                .update();

        MvcTestResult approvers = fixtures.get(operator, "/api/v1/user/approver");
        MvcTestResult missing = receiptWithReviewer(null);
        MvcTestResult notApprover = receiptWithReviewer(operatorId);
        MvcTestResult inactive = receiptWithReviewer(stoppedId);

        assertThat(approvers).hasStatus(HttpStatus.OK);
        String body = approvers.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(body).contains(approverId.toString()).doesNotContain(operatorId.toString(), stoppedId.toString());
        assertThat(missing).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(missing).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("REQUIRED");
        assertThat(notApprover)
                .bodyJson()
                .extractingPath("$.data.errors[0].code")
                .isEqualTo("NOT_APPROVER");
        assertThat(inactive).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("reviewerId");
    }

    @Test
    void APPROVE가_없으면_자기가_올린_요청만_본다() {
        UUID review = unplannedReceipt();
        Cookie other = logins.loginWithPermissions("STOCK_OPERATE");

        assertThat(fixtures.get(operator, "/api/v1/admin/review/{id}", review)).hasStatus(HttpStatus.OK);
        assertThat(fixtures.get(operator, "/api/v1/admin/review?mine=true"))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(1);
        assertThat(fixtures.get(other, "/api/v1/admin/review/{id}", review)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(fixtures.get(other, "/api/v1/admin/review?requestedBy={id}", operatorId))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(0);
    }

    @Test
    void 승인_반려_확인은_APPROVE만() {
        UUID review = unplannedReceipt();

        MvcTestResult result = mvc.post()
                .uri("/api/v1/admin/review/{id}/confirm", review)
                .cookie(operator)
                .with(TestLogins.xsrf())
                .contentType("application/json")
                .content("{\"version\":0}")
                .exchange();

        assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(decide(operator, review, "approve", 0, "\"reason\":\"ok\"")).hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void 승인하면_대상_모듈이_같은_트랜잭션에서_받는다() {
        UUID target = UUID.randomUUID();
        UUID review = approvalRequest(target);

        MvcTestResult result = decide(approver, review, "approve", 0, "\"reason\":\"차이 맞음\"");

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo("APPROVED");
        assertThat(result).bodyJson().extractingPath("$.data.kind").isEqualTo("APPROVAL");
        assertThat(TargetModule.received)
                .anyMatch(e -> e.targetId().equals(target)
                        && e.approved()
                        && e.reason().equals("차이 맞음"));
    }

    @Test
    void 대상_모듈이_처리하지_못하면_승인도_저장되지_않는다() {
        UUID target = UUID.randomUUID();
        UUID review = approvalRequest(target);
        TargetModule.failFor = target;

        MvcTestResult result = decide(approver, review, "approve", 0, "\"reason\":\"ok\"");

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(status(review)).isEqualTo("PENDING");
    }

    @Test
    void version이_다르면_409() {
        UUID review = approvalRequest(UUID.randomUUID());

        assertThat(decide(approver, review, "approve", 3, "\"reason\":\"ok\"")).hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void RL4_거두기는_요청한_사람만_승인_종류의_대기_요청에_하고_대상_모듈이_받는다() {
        UUID target = UUID.randomUUID();
        UUID review = approvalRequest(target);
        requestedNotification(approverId, review);
        UUID check = unplannedReceipt();

        MvcTestResult confirmKind = decide(operator, check, "withdraw", 0, "\"reason\":\"\"");
        MvcTestResult stale = decide(operator, review, "withdraw", 3, "\"reason\":\"\"");
        MvcTestResult withdrawn = decide(operator, review, "withdraw", 0, "\"reason\":\"잘못 올림\"");

        assertThat(confirmKind).bodyJson().extractingPath("$.code").isEqualTo("REVIEW_KIND_MISMATCH");
        assertThat(stale).hasStatus(HttpStatus.CONFLICT);
        assertThat(withdrawn).hasStatus(HttpStatus.OK);
        assertThat(withdrawn).bodyJson().extractingPath("$.data.status").isEqualTo("WITHDRAWN");
        assertThat(withdrawn).bodyJson().extractingPath("$.data.decisionReason").isEqualTo("잘못 올림");
        assertThat(TargetModule.received).anyMatch(e -> e.targetId().equals(target) && e.withdrawn());
        // 알림은 만들지 않고 승인자의 요청 알림만 읽음으로 바꾼다.
        assertThat(jdbc.sql("""
                        SELECT count(*) FROM admin.notifications
                        WHERE target_id = :review AND (read_at IS NULL OR notification_type <> 'REVIEW_REQUESTED')
                        """).param("review", review).query(Integer.class).single())
                .isZero();
        assertThat(fixtures.get(approver, "/api/v1/admin/review?status=WITHDRAWN&requestedBy={by}", operatorId))
                .bodyJson()
                .extractingPath("$.data.items[0].id")
                .isEqualTo(review.toString());
    }

    @Test
    void 반려는_사유가_필요하고_요청한_사람에게_알림을_만든다() {
        UUID target = UUID.randomUUID();
        UUID review = approvalRequest(target);

        MvcTestResult blank = decide(approver, review, "reject", 0, "\"reason\":\"\"");
        MvcTestResult rejected = decide(approver, review, "reject", 0, "\"reason\":\"수량 다시 세기\"");

        assertThat(blank).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(rejected).hasStatus(HttpStatus.OK);
        assertThat(rejected).bodyJson().extractingPath("$.data.status").isEqualTo("REJECTED");
        assertThat(TargetModule.received).anyMatch(e -> e.targetId().equals(target) && !e.approved());

        MvcTestResult notifications = fixtures.get(operator, "/api/v1/admin/notification");
        assertThat(notifications)
                .bodyJson()
                .extractingPath("$.data.unreadCount")
                .isEqualTo(1);
        assertThat(notifications)
                .bodyJson()
                .extractingPath("$.data.items[0].notificationType")
                .isEqualTo("REVIEW_REJECTED");
        assertThat(notifications)
                .bodyJson()
                .extractingPath("$.data.items[0].target.id")
                .isEqualTo(review.toString());
        assertThat((String) read(notifications, "$.data.items[0].message")).contains("수량 다시 세기");
    }

    @Test
    void 승인하면_요청한_사람에게_요청의_대상을_가리키는_승인_알림이_간다() {
        UUID target = UUID.randomUUID();
        UUID review = approvalRequest(target);

        decide(approver, review, "approve", 0, "\"reason\":\"맞음\"");

        MvcTestResult notifications = fixtures.get(operator, "/api/v1/admin/notification");
        assertThat(notifications).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(notifications)
                .bodyJson()
                .extractingPath("$.data.items[0].notificationType")
                .isEqualTo("REVIEW_APPROVED");
        assertThat(notifications)
                .bodyJson()
                .extractingPath("$.data.items[0].title")
                .isEqualTo("승인 요청이 승인되었습니다");
        assertThat(notifications)
                .bodyJson()
                .extractingPath("$.data.items[0].target.type")
                .isEqualTo("LOAN_SETTLEMENT");
        assertThat(notifications)
                .bodyJson()
                .extractingPath("$.data.items[0].target.id")
                .isEqualTo(target.toString());
        assertThat((String) read(notifications, "$.data.items[0].message")).contains("동급 모델 정산", "맞음");
    }

    @Test
    void 요청한_사람이_직접_승인하거나_반려하면_자기에게_알리지_않는다() {
        UUID approved = approvalRequest(UUID.randomUUID(), approverId);
        UUID rejected = approvalRequest(UUID.randomUUID(), approverId);

        assertThat(decide(approver, approved, "approve", 0, "\"reason\":\"맞음\""))
                .hasStatus(HttpStatus.OK);
        assertThat(decide(approver, rejected, "reject", 0, "\"reason\":\"다시\"")).hasStatus(HttpStatus.OK);

        Integer count =
                jdbc.sql("""
                        SELECT count(*) FROM admin.notifications
                        WHERE recipient_user_id = :me AND notification_type IN ('REVIEW_APPROVED', 'REVIEW_REJECTED')
                        """).param("me", approverId).query(Integer.class).single();
        assertThat(count).isZero();
    }

    @Test
    void 사후_확인은_요청한_사람에게_알리지_않는다() {
        UUID review = unplannedReceipt();

        MvcTestResult confirmed = mvc.post()
                .uri("/api/v1/admin/review/{id}/confirm", review)
                .cookie(approver)
                .with(TestLogins.xsrf())
                .contentType("application/json")
                .content("{\"version\":0}")
                .exchange();

        assertThat(confirmed).hasStatus(HttpStatus.OK);
        assertThat(fixtures.get(operator, "/api/v1/admin/notification"))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(0);
    }

    @Test
    void 확인하거나_반려하면_그_요청의_요청_알림은_읽음이_된다() {
        UUID checked = unplannedReceipt();
        UUID rejected = approvalRequest(UUID.randomUUID());
        requestedNotification(approverId, rejected);
        UUID untouched = approvalRequest(UUID.randomUUID());
        requestedNotification(approverId, untouched);
        assertThat(fixtures.get(approver, "/api/v1/admin/notification"))
                .bodyJson()
                .extractingPath("$.data.unreadCount")
                .isEqualTo(3);

        mvc.post()
                .uri("/api/v1/admin/review/{id}/confirm", checked)
                .cookie(approver)
                .with(TestLogins.xsrf())
                .contentType("application/json")
                .content("{\"version\":0}")
                .exchange();
        decide(approver, rejected, "reject", 0, "\"reason\":\"다시\"");

        MvcTestResult unread = fixtures.get(approver, "/api/v1/admin/notification?unreadOnly=true");
        assertThat(unread).bodyJson().extractingPath("$.data.unreadCount").isEqualTo(1);
        assertThat(unread)
                .bodyJson()
                .extractingPath("$.data.items[0].target.id")
                .isEqualTo(untouched.toString());
        assertThat(fixtures.get(approver, "/api/v1/admin/notification"))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(3);
    }

    @Test
    void 알림_종류를_빼면_목록과_읽지_않은_수_모두에서_빠진다() {
        notification(operatorId);
        requestedNotification(operatorId, UUID.randomUUID());
        requestedNotification(operatorId, UUID.randomUUID());

        MvcTestResult all = fixtures.get(operator, "/api/v1/admin/notification");
        MvcTestResult excluded = fixtures.get(operator, "/api/v1/admin/notification?excludeTypes=REVIEW_REQUESTED");
        MvcTestResult unreadExcluded =
                fixtures.get(operator, "/api/v1/admin/notification?unreadOnly=true&excludeTypes=REVIEW_REQUESTED");
        MvcTestResult both = fixtures.get(
                operator, "/api/v1/admin/notification?excludeTypes=REVIEW_REQUESTED&excludeTypes=INTEGRITY_ALERT");

        assertThat(all).bodyJson().extractingPath("$.data.totalCount").isEqualTo(3);
        assertThat(all).bodyJson().extractingPath("$.data.unreadCount").isEqualTo(3);
        assertThat(excluded).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(excluded).bodyJson().extractingPath("$.data.unreadCount").isEqualTo(1);
        assertThat(excluded)
                .bodyJson()
                .extractingPath("$.data.items[0].notificationType")
                .isEqualTo("INTEGRITY_ALERT");
        assertThat(unreadExcluded)
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(1);
        assertThat(both).bodyJson().extractingPath("$.data.totalCount").isEqualTo(0);
        assertThat(both).bodyJson().extractingPath("$.data.unreadCount").isEqualTo(0);
    }

    @Test
    void 알림은_내_것만_읽음으로_바꾼다() {
        UUID mine = notification(operatorId);
        UUID second = notification(operatorId);
        UUID others = notification(UUID.randomUUID());

        MvcTestResult none = markRead(operator, "{}");
        MvcTestResult one = markRead(operator, "{\"ids\":[\"%s\",\"%s\"]}".formatted(mine, others));
        MvcTestResult again = markRead(operator, "{\"ids\":[\"%s\"]}".formatted(mine));

        assertThat(none).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(one).bodyJson().extractingPath("$.data.updatedCount").isEqualTo(1);
        assertThat(again).bodyJson().extractingPath("$.data.updatedCount").isEqualTo(0);
        MvcTestResult unread = fixtures.get(operator, "/api/v1/admin/notification?unreadOnly=true");
        assertThat(unread).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(unread).bodyJson().extractingPath("$.data.items[0].id").isEqualTo(second.toString());
        assertThat(markRead(operator, "{\"all\":true}"))
                .bodyJson()
                .extractingPath("$.data.updatedCount")
                .isEqualTo(1);
        assertThat(fixtures.get(operator, "/api/v1/admin/notification"))
                .bodyJson()
                .extractingPath("$.data.unreadCount")
                .isEqualTo(0);
        assertThat(fixtures.get(operator, "/api/v1/admin/notification"))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(2);
    }

    /** 운영자가 발주 없이 입고해 확인 요청을 만든다. */
    private UUID unplannedReceipt() {
        MvcTestResult result = fixtures.post(operator, "/api/v1/inventory/unplanned-receipt", """
                {"businessDate":"%s","counterpartyPartnerId":"%s","reasonCode":"SAMPLE","reason":"샘플",
                 "reviewerId":"%s","lines":[{"productId":"%s","locationId":"%s","quantity":1}]}
                """.formatted(
                        today(), fixtures.partner(), approverId, fixtures.product(false), fixtures.internalLocation()));
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return UUID.fromString(read(result, "$.data.reviewRequestId"));
    }

    private MvcTestResult receiptWithReviewer(UUID reviewer) {
        return fixtures.post(operator, "/api/v1/inventory/unplanned-receipt", """
                {"businessDate":"%s","counterpartyPartnerId":"%s","reasonCode":"SAMPLE","reason":"샘플",%s
                 "lines":[{"productId":"%s","locationId":"%s","quantity":1}]}
                """.formatted(
                        today(),
                        fixtures.partner(),
                        reviewer == null ? "" : "\"reviewerId\":\"%s\",".formatted(reviewer),
                        fixtures.product(false),
                        fixtures.internalLocation()));
    }

    /** 승인 종류(동급 모델 정산) 요청. 대상 종류가 대차 문서가 아니라 대차 모듈은 받지 않고 시험 모듈만 받는다. */
    private UUID approvalRequest(UUID target) {
        return approvalRequest(target, operatorId);
    }

    private UUID approvalRequest(UUID target, UUID requester) {
        return jdbc.sql("""
                        INSERT INTO admin.review_requests (request_type, target_type, target_id, summary, requested_by)
                        VALUES ('EQUIVALENT_SETTLEMENT', 'LOAN_SETTLEMENT', :target, '동급 모델 정산', :by) RETURNING id
                        """)
                .param("target", target)
                .param("by", requester)
                .query(UUID.class)
                .single();
    }

    private UUID notification(UUID recipient) {
        return jdbc.sql("""
                        INSERT INTO admin.notifications (recipient_user_id, notification_type, title)
                        VALUES (:recipient, 'INTEGRITY_ALERT', '점검') RETURNING id
                        """).param("recipient", recipient).query(UUID.class).single();
    }

    /** 승인자에게 간 요청 알림. 시험용 승인 요청은 행을 직접 넣어 알림이 없으므로 따로 넣는다. */
    private void requestedNotification(UUID recipient, UUID review) {
        jdbc.sql("""
                        INSERT INTO admin.notifications (recipient_user_id, notification_type, title, target_type, target_id)
                        VALUES (:recipient, 'REVIEW_REQUESTED', '승인 요청이 왔습니다', 'REVIEW_REQUEST', :review)
                        """).param("recipient", recipient).param("review", review).update();
    }

    private String status(UUID review) {
        return jdbc.sql("SELECT status FROM admin.review_requests WHERE id = :id")
                .param("id", review)
                .query(String.class)
                .single();
    }

    private MvcTestResult decide(Cookie session, UUID review, String action, int version, String reason) {
        return fixtures.post(
                session,
                "/api/v1/admin/review/" + review + "/" + action,
                "{\"version\":%d,%s}".formatted(version, reason));
    }

    private MvcTestResult markRead(Cookie session, String body) {
        return fixtures.post(session, "/api/v1/admin/notification/read", body);
    }

    /** 승인 종류 요청의 대상 모듈 대신. {@link #failFor} 대상이면 처리하지 못한다. */
    @TestConfiguration
    static class TargetModule {

        static final List<ReviewDecided> received = new CopyOnWriteArrayList<>();
        static volatile UUID failFor;

        @EventListener
        void on(ReviewDecided event) {
            if (event.targetId().equals(failFor)) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "대상을 처리하지 못했습니다", null, null);
            }
            received.add(event);
        }
    }
}
