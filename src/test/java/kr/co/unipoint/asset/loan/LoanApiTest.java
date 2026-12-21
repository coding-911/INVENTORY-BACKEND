package kr.co.unipoint.asset.loan;

import static kr.co.unipoint.asset.support.StockFixtures.newCode;
import static kr.co.unipoint.asset.support.StockFixtures.read;
import static kr.co.unipoint.asset.support.StockFixtures.today;
import static kr.co.unipoint.asset.support.TestLogins.xsrf;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.time.format.DateTimeFormatter;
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
 * 대차 문서 목록·만들기·상세·수정·삭제·복구·기한 바꾸기·대여 승인 (API 목록 "대차 문서 …", INV-41·INV-53·INV-54·INV-77). 조회는 누구나, 나머지는
 * {@code STOCK_OPERATE}, 기준일 전 대차는 {@code STOCK_ADJUST}도.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LoanApiTest {

    private static final String LOAN = "/api/v1/loan";

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    StockFixtures fixtures;
    TestLogins logins;
    Cookie viewer;
    Cookie operator;
    Cookie approver;
    UUID approverId;
    UUID partner;
    UUID product;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        viewer = logins.loginWithPermissions();
        operator = logins.loginWithPermissions("STOCK_OPERATE");
        approver = logins.loginWithPermissions("APPROVE");
        approverId = logins.idOf(approver);
        partner = fixtures.partner();
        product = fixtures.product(false);
    }

    @Test
    void 권한이_없으면_만들고_고칠_수_없고_조회는_누구나_한다() {
        assertThat(fixtures.post(viewer, LOAN, borrow(3))).hasStatus(HttpStatus.FORBIDDEN);
        String id = read(create(borrow(3)), "$.data.id");

        assertThat(fixtures.get(viewer, LOAN + "/{id}", id)).hasStatus(HttpStatus.OK);
        assertThat(fixtures.get(viewer, LOAN + "?partnerId={p}", partner)).hasStatus(HttpStatus.OK);
        assertThat(patch(viewer, id, update(0, product, 3, null))).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(delete(viewer, id, 0)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.post(viewer, LOAN + "/" + id + "/due-date", dueDate(0, "2027-01-31")))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.post(viewer, LOAN + "/" + id + "/restore", "{\"version\":0}"))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void 차입을_만들면_번호가_붙고_승인이_없으며_변경_이력은_비어_있다() {
        MvcTestResult result = create(borrow(3));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        String loanNo = read(result, "$.data.loanNo");
        assertThat(loanNo).startsWith("LN-" + today().format(DateTimeFormatter.BASIC_ISO_DATE) + "-");
        assertThat(result).bodyJson().extractingPath("$.data.direction").isEqualTo("IN");
        assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo("OPEN");
        assertThat(result).bodyJson().extractingPath("$.data.approval").isNull();
        assertThat(result).bodyJson().extractingPath("$.data.updatedAt").isNull();
        assertThat(result).bodyJson().extractingPath("$.data.partner.id").isEqualTo(partner.toString());
        assertThat(result).bodyJson().extractingPath("$.data.lines[0].lineNo").isEqualTo(1);
        assertThat(result).bodyJson().extractingPath("$.data.lines[0].quantity").isEqualTo(3);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].movedQuantity")
                .isEqualTo(0);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].remainingQuantity")
                .isEqualTo(3);
        assertThat(result).bodyJson().extractingPath("$.data.changes").asArray().isEmpty();
        assertThat(result).bodyJson().doesNotHavePath("$.data.reviewRequestId");
    }

    @Test
    void INV41_대여는_승인_요청이_함께_생기고_승인하면_승인한_사람과_승인_결과가_남는다() {
        MvcTestResult result = create(lend(2));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.approval.status").isEqualTo("PENDING");
        String id = read(result, "$.data.id");
        String review = read(result, "$.data.reviewRequestId");
        MvcTestResult request = fixtures.get(approver, "/api/v1/admin/review/{id}", review);
        assertThat(request).bodyJson().extractingPath("$.data.requestType").isEqualTo("LOAN_OUT");
        assertThat(request).bodyJson().extractingPath("$.data.target.id").isEqualTo(id);

        MvcTestResult pending = fixtures.get(operator, LOAN + "/{id}", id);
        assertThat(pending).bodyJson().extractingPath("$.data.reviews[0].id").isEqualTo(review);
        assertThat(pending)
                .bodyJson()
                .extractingPath("$.data.reviews[0].status")
                .isEqualTo("PENDING");
        assertThat(pending)
                .bodyJson()
                .extractingPath("$.data.reviews[0].reviewer.id")
                .isEqualTo(approverId.toString());

        assertThat(decide(review, "approve", "확인")).hasStatus(HttpStatus.OK);

        MvcTestResult detail = fixtures.get(operator, LOAN + "/{id}", id);
        assertThat(detail).bodyJson().extractingPath("$.data.approval.status").isEqualTo("APPROVED");
        assertThat(detail).bodyJson().extractingPath("$.data.reviews.length()").isEqualTo(1);
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.reviews[0].requestType")
                .isEqualTo("LOAN_OUT");
        assertThat(detail).bodyJson().extractingPath("$.data.reviews[0].status").isEqualTo("APPROVED");
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.reviews[0].decidedBy.id")
                .isEqualTo(approverId.toString());
        MvcTestResult listed = fixtures.get(operator, LOAN + "?loanNo={no}", (String) read(detail, "$.data.loanNo"));
        assertThat(listed).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(listed).bodyJson().doesNotHavePath("$.data.items[0].reviews");
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.approval.approvedBy.id")
                .isEqualTo(approverId.toString());
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.approval.approvedAt")
                .isNotNull();
        assertThat(detail).bodyJson().extractingPath("$.data.changes[0].field").isEqualTo("approvalStatus");
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.changes[0].newValue")
                .isEqualTo("APPROVED");
    }

    @Test
    void RL4_요청한_사람이_대여_승인_요청을_거두면_요청_전으로_돌아가고_다시_요청할_수_있다() {
        MvcTestResult created = create(lend(2));
        String id = read(created, "$.data.id");
        String review = read(created, "$.data.reviewRequestId");

        MvcTestResult withdrawn = fixtures.post(operator, "/api/v1/admin/review/" + review + "/withdraw", """
                {"version":0,"reason":"수량을 다시 정한다"}""");

        assertThat(withdrawn).hasStatus(HttpStatus.OK);
        assertThat(withdrawn).bodyJson().extractingPath("$.data.status").isEqualTo("WITHDRAWN");
        MvcTestResult detail = fixtures.get(operator, LOAN + "/{id}", id);
        assertThat(detail).bodyJson().extractingPath("$.data.approval.status").isEqualTo("REQUIRED");
        assertThat(detail).bodyJson().extractingPath("$.data.reviews[0].status").isEqualTo("WITHDRAWN");
        assertThat(detail).bodyJson().extractingPath("$.data.changes[0].reason").isEqualTo("수량을 다시 정한다");
        int version = read(detail, "$.data.version");
        assertThat(approvalRequest(id, version)).hasStatus(HttpStatus.OK);
    }

    @Test
    void INV41_반려된_대여는_다시_승인을_요청하고_대기_중이면_다시_요청할_수_없다() {
        MvcTestResult created = create(lend(2));
        String id = read(created, "$.data.id");
        decide(read(created, "$.data.reviewRequestId"), "reject", "수량 확인");
        MvcTestResult rejected = fixtures.get(operator, LOAN + "/{id}", id);
        assertThat(rejected).bodyJson().extractingPath("$.data.approval.status").isEqualTo("REJECTED");
        assertThat(rejected)
                .bodyJson()
                .extractingPath("$.data.changes[0].reason")
                .isEqualTo("수량 확인");
        int version = read(rejected, "$.data.version");

        MvcTestResult again = approvalRequest(id, version);

        assertThat(again).hasStatus(HttpStatus.OK);
        assertThat(again).bodyJson().extractingPath("$.data.approval.status").isEqualTo("PENDING");
        assertThat(again).bodyJson().extractingPath("$.data.reviewRequestId").isNotNull();
        assertThat(rejected)
                .bodyJson()
                .extractingPath("$.data.reviews[0].status")
                .isEqualTo("REJECTED");
        assertThat(rejected)
                .bodyJson()
                .extractingPath("$.data.reviews[0].decisionReason")
                .isEqualTo("수량 확인");
        assertThat(again).bodyJson().extractingPath("$.data.reviews.length()").isEqualTo(1);
        assertThat(again)
                .bodyJson()
                .extractingPath("$.data.reviews[0].id")
                .isEqualTo(read(again, "$.data.reviewRequestId"));
        assertThat(again).bodyJson().extractingPath("$.data.reviews[0].status").isEqualTo("PENDING");
        MvcTestResult twice = approvalRequest(id, (Integer) read(again, "$.data.version"));
        assertThat(twice).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(twice).bodyJson().extractingPath("$.code").isEqualTo("LOAN_STATE_INVALID");
    }

    @Test
    void 대여는_승인자를_골라야_하고_차입은_승인_요청을_할_수_없다() {
        MvcTestResult noReviewer = create(body("OUT", false, product, 1, null));
        assertThat(noReviewer).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(noReviewer)
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("reviewerId");

        String id = read(create(borrow(1)), "$.data.id");
        MvcTestResult borrowApproval = approvalRequest(id, 0);
        assertThat(borrowApproval).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(borrowApproval).bodyJson().extractingPath("$.code").isEqualTo("LOAN_STATE_INVALID");
    }

    @Test
    void INV41_기준일_전_대차는_STOCK_ADJUST가_있어야_만들고_승인이_없다() {
        assertThat(create(body("OUT", true, product, 1, null))).hasStatus(HttpStatus.FORBIDDEN);
        Cookie adjuster = logins.loginWithPermissions("STOCK_OPERATE", "STOCK_ADJUST");

        MvcTestResult result = fixtures.post(adjuster, LOAN, body("OUT", true, product, 1, null));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.preCutover").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.data.approval").isNull();
        assertThat(result).bodyJson().doesNotHavePath("$.data.reviewRequestId");
    }

    @Test
    void INV70_사용_중지된_제품과_거래처_진행_중이_아닌_프로젝트로는_만들_수_없다() {
        UUID inactive = fixtures.product(false);
        fixtures.set("product.products", inactive, "is_active = false");
        MvcTestResult inactiveProduct = create(body("IN", false, inactive, 1, null));
        assertThat(inactiveProduct).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(inactiveProduct).bodyJson().extractingPath("$.code").isEqualTo("PRODUCT_INACTIVE");

        fixtures.set("partner.partners", partner, "is_active = false");
        MvcTestResult inactivePartner = create(borrow(1));
        assertThat(inactivePartner)
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("partnerId");
        assertThat(inactivePartner)
                .bodyJson()
                .extractingPath("$.data.errors[0].code")
                .isEqualTo("INACTIVE");

        partner = fixtures.partner();
        MvcTestResult closed = create(body("IN", false, product, 1, project("COMPLETED")));
        assertThat(closed).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("projectId");
        assertThat(create(body("IN", false, product, 1, project("ACTIVE")))).hasStatus(HttpStatus.CREATED);
    }

    @Test
    void INV53_수정하면_바뀐_항목과_더하고_뺀_품목이_이력에_남고_뺀_줄_번호는_다시_쓰지_않는다() {
        UUID other = fixtures.product(false);
        MvcTestResult created = create(borrowTwo(other));
        String id = read(created, "$.data.id");
        String first = read(created, "$.data.lines[0].id");

        MvcTestResult updated = patch(operator, id, """
                {"partnerId":"%s","note":"급함","version":0,
                 "lines":[{"id":"%s","productId":"%s","quantity":5},{"productId":"%s","quantity":1}]}
                """.formatted(partner, first, product, other));

        assertThat(updated).hasStatus(HttpStatus.OK);
        assertThat(updated).bodyJson().extractingPath("$.data.version").isEqualTo(1);
        assertThat(updated).bodyJson().extractingPath("$.data.note").isEqualTo("급함");
        assertThat(updated).bodyJson().extractingPath("$.data.lines.length()").isEqualTo(2);
        assertThat(updated)
                .bodyJson()
                .extractingPath("$.data.lines[0].quantity")
                .isEqualTo(5);
        assertThat(updated).bodyJson().extractingPath("$.data.lines[1].lineNo").isEqualTo(3);
        assertThat(updated)
                .bodyJson()
                .extractingPath("$.data.changes[*].field")
                .asArray()
                .containsExactlyInAnyOrder("note", "quantity", "lineRemoved", "lineAdded");
        assertThat(updated)
                .bodyJson()
                .extractingPath("$.data.changes[?(@.field == 'lineAdded')].lineNo")
                .asArray()
                .containsExactly(3);
    }

    @Test
    void 변경_이력의_상대_업체와_제품은_id가_아니라_이름으로_보인다() {
        UUID other = fixtures.product(false);
        MvcTestResult created = create(borrow(3));
        String id = read(created, "$.data.id");
        String line = read(created, "$.data.lines[0].id");
        UUID before = partner;
        partner = fixtures.partner();

        MvcTestResult updated = patch(operator, id, update(0, other, 3, line));

        assertThat(updated).hasStatus(HttpStatus.OK);
        assertThat(updated)
                .bodyJson()
                .extractingPath("$.data.changes[?(@.field == 'partnerId')].oldValue")
                .asArray()
                .containsExactly(partnerName(before));
        assertThat(updated)
                .bodyJson()
                .extractingPath("$.data.changes[?(@.field == 'partnerId')].newValue")
                .asArray()
                .containsExactly(partnerName(partner));
        assertThat(updated)
                .bodyJson()
                .extractingPath("$.data.changes[?(@.field == 'productId')].oldValue")
                .asArray()
                .containsExactly(productName(product));
        assertThat(updated)
                .bodyJson()
                .extractingPath("$.data.changes[?(@.field == 'productId')].newValue")
                .asArray()
                .containsExactly(productName(other));
    }

    private String partnerName(UUID id) {
        return jdbc.sql("SELECT partner_name FROM partner.partners WHERE id = :id")
                .param("id", id)
                .query(String.class)
                .single();
    }

    private String productName(UUID id) {
        return jdbc.sql("SELECT item_code || ' ' || product_name FROM product.products WHERE id = :id")
                .param("id", id)
                .query(String.class)
                .single();
    }

    @Test
    void 받거나_내보낸_품목은_제품을_바꾸거나_빼거나_그_아래로_줄일_수_없고_문서도_지울_수_없다() {
        UUID other = fixtures.product(false);
        MvcTestResult created = create(borrow(3));
        String id = read(created, "$.data.id");
        String line = read(created, "$.data.lines[0].id");
        jdbc.sql("UPDATE loan.loan_lines SET moved_quantity = 2 WHERE id = :id")
                .param("id", UUID.fromString(line))
                .update();

        MvcTestResult product = patch(operator, id, update(0, other, 3, line));
        assertThat(product).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("lines[0].productId");
        assertThat(product).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("HAS_MOVEMENT");
        MvcTestResult below = patch(operator, id, update(0, this.product, 1, line));
        assertThat(below).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("BELOW_MOVED");
        MvcTestResult removed = patch(operator, id, update(0, other, 1, null));
        assertThat(removed).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("lines");
        MvcTestResult otherPartner = patch(operator, id, """
                {"partnerId":"%s","version":0,"lines":[{"id":"%s","productId":"%s","quantity":3}]}
                """.formatted(fixtures.partner(), line, this.product));
        assertThat(otherPartner).bodyJson().extractingPath("$.code").isEqualTo("LOAN_STATE_INVALID");

        assertThat(patch(operator, id, update(0, this.product, 2, line))).hasStatus(HttpStatus.OK);
        MvcTestResult deleted = delete(operator, id, 1);
        assertThat(deleted).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(deleted).bodyJson().extractingPath("$.code").isEqualTo("LOAN_HAS_HISTORY");
    }

    @Test
    void INV41_승인된_대여의_품목을_바꾸면_승인을_다시_받는다() {
        MvcTestResult created = create(lend(2));
        String id = read(created, "$.data.id");
        String line = read(created, "$.data.lines[0].id");
        decide(read(created, "$.data.reviewRequestId"), "approve", "확인");
        int version = read(fixtures.get(operator, LOAN + "/{id}", id), "$.data.version");

        MvcTestResult noReviewer = patch(operator, id, update(version, product, 4, line));
        assertThat(noReviewer)
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("reviewerId");
        MvcTestResult noteOnly = patch(operator, id, """
                {"partnerId":"%s","note":"메모","version":%d,"lines":[{"id":"%s","productId":"%s","quantity":2}]}
                """.formatted(partner, version, line, product));
        assertThat(noteOnly).bodyJson().extractingPath("$.data.approval.status").isEqualTo("APPROVED");

        MvcTestResult changed = patch(operator, id, """
                {"partnerId":"%s","note":"메모","version":%d,"reviewerId":"%s",
                 "lines":[{"id":"%s","productId":"%s","quantity":4}]}
                """.formatted(partner, version + 1, approverId, line, product));

        assertThat(changed).hasStatus(HttpStatus.OK);
        assertThat(changed).bodyJson().extractingPath("$.data.version").isEqualTo(version + 2);
        assertThat(changed).bodyJson().extractingPath("$.data.approval.status").isEqualTo("PENDING");
        assertThat(changed)
                .bodyJson()
                .extractingPath("$.data.approval.approvedBy")
                .isNull();
        assertThat(fixtures.get(
                        approver, "/api/v1/admin/review/{id}", (String) read(changed, "$.data.reviewRequestId")))
                .bodyJson()
                .extractingPath("$.data.status")
                .isEqualTo("PENDING");
    }

    @Test
    void INV54_지우면_대기_중인_승인_요청이_닫히고_복구한_뒤_다시_요청한다() {
        MvcTestResult created = create(lend(1));
        String id = read(created, "$.data.id");
        String review = read(created, "$.data.reviewRequestId");

        assertThat(delete(operator, id, 0)).hasStatus(HttpStatus.OK);

        assertThat(fixtures.get(approver, "/api/v1/admin/review/{id}", review))
                .bodyJson()
                .extractingPath("$.data.status")
                .isNotEqualTo("PENDING");
        MvcTestResult deletedList =
                fixtures.get(operator, LOAN + "?deleted=true&loanNo={no}", (String) read(created, "$.data.loanNo"));
        assertThat(deletedList).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(deletedList)
                .bodyJson()
                .extractingPath("$.data.items[0].deletedBy")
                .isNotNull();
        int version = read(deletedList, "$.data.items[0].version");
        assertThat(fixtures.get(operator, LOAN + "?loanNo={no}", (String) read(created, "$.data.loanNo")))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(0);
        assertThat(fixtures.post(operator, LOAN + "/" + id + "/restore", "{\"version\":%d}".formatted(version + 1)))
                .hasStatus(HttpStatus.CONFLICT);

        MvcTestResult restored =
                fixtures.post(operator, LOAN + "/" + id + "/restore", "{\"version\":%d}".formatted(version));

        assertThat(restored).hasStatus(HttpStatus.OK);
        assertThat(restored).bodyJson().doesNotHavePath("$.data.deletedAt");
        assertThat(restored).bodyJson().extractingPath("$.data.approval.status").isEqualTo("REQUIRED");
        assertThat(fixtures.post(operator, LOAN + "/" + id + "/restore", "{\"version\":%d}".formatted(version + 1)))
                .hasStatus(HttpStatus.NOT_FOUND);
        assertThat(approvalRequest(id, (Integer) read(restored, "$.data.version")))
                .bodyJson()
                .extractingPath("$.data.approval.status")
                .isEqualTo("PENDING");
    }

    @Test
    void 받은_version이_다르면_409다() {
        String id = read(create(borrow(1)), "$.data.id");

        assertThat(patch(operator, id, update(3, product, 1, null))).hasStatus(HttpStatus.CONFLICT);
        assertThat(delete(operator, id, 3)).hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void INV77_기한을_바꾸면_사유가_이력에_남고_바꿀_때마다_확인_요청을_만든다() {
        String id = read(create(borrow(1)), "$.data.id");

        MvcTestResult changed = fixtures.post(operator, LOAN + "/" + id + "/due-date", dueDate(0, "2027-01-31"));

        assertThat(changed).hasStatus(HttpStatus.OK);
        assertThat(changed).bodyJson().extractingPath("$.data.dueDate").isEqualTo("2027-01-31");
        assertThat(changed).bodyJson().extractingPath("$.data.changes[0].field").isEqualTo("dueDate");
        assertThat(changed)
                .bodyJson()
                .extractingPath("$.data.changes[0].newValue")
                .isEqualTo("2027-01-31");
        assertThat(changed)
                .bodyJson()
                .extractingPath("$.data.changes[0].reason")
                .isEqualTo("업체 요청");
        String review = read(changed, "$.data.reviewRequestId");
        assertThat(fixtures.get(approver, "/api/v1/admin/review/{id}", review))
                .bodyJson()
                .extractingPath("$.data.requestType")
                .isEqualTo("LOAN_DUE_CHANGE");
        MvcTestResult same = fixtures.post(operator, LOAN + "/" + id + "/due-date", dueDate(1, "2027-01-31"));
        assertThat(same).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("UNCHANGED");
        MvcTestResult again = fixtures.post(operator, LOAN + "/" + id + "/due-date", dueDate(1, "2027-02-28"));
        String second = read(again, "$.data.reviewRequestId");
        assertThat(second).isNotEqualTo(review);
        assertThat(fixtures.get(approver, "/api/v1/admin/review/{id}", review))
                .bodyJson()
                .extractingPath("$.data.status")
                .isEqualTo("PENDING");
        assertThat(fixtures.get(approver, "/api/v1/admin/review/{id}", second))
                .bodyJson()
                .extractingPath("$.data.summary")
                .asString()
                .contains("2027-01-31 → 2027-02-28");

        jdbc.sql("UPDATE loan.loan_documents SET status = 'SETTLED' WHERE id = :id")
                .param("id", UUID.fromString(id))
                .update();
        MvcTestResult settled = fixtures.post(operator, LOAN + "/" + id + "/due-date", dueDate(2, "2027-03-31"));
        assertThat(settled).bodyJson().extractingPath("$.code").isEqualTo("LOAN_STATE_INVALID");
    }

    @Test
    void 목록은_기한_지남_제품_방향_번호로_필터한다() {
        UUID other = fixtures.product(false);
        String overdue = read(create(borrow(1)), "$.data.id");
        jdbc.sql("UPDATE loan.loan_documents SET due_date = :d WHERE id = :id")
                .param("d", today().minusDays(3))
                .param("id", UUID.fromString(overdue))
                .update();
        create(body("IN", false, other, 1, null));
        create(lend(1));

        MvcTestResult overdueList = fixtures.get(operator, LOAN + "?partnerId={p}&overdue=true", partner);
        assertThat(overdueList).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(overdueList).bodyJson().extractingPath("$.data.items[0].id").isEqualTo(overdue);
        assertThat(overdueList)
                .bodyJson()
                .extractingPath("$.data.items[0].overdueDays")
                .isEqualTo(3);
        assertThat(overdueList)
                .bodyJson()
                .extractingPath("$.data.items[0].lines.length()")
                .isEqualTo(1);
        assertThat(overdueList).bodyJson().doesNotHavePath("$.data.items[0].changes");
        assertThat(fixtures.get(operator, LOAN + "?partnerId={p}&productId={q}", partner, other))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(1);
        assertThat(fixtures.get(operator, LOAN + "?partnerId={p}&direction=OUT&status=OPEN", partner))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(1);
        assertThat(fixtures.get(operator, LOAN + "?partnerId={p}&sort=dueDate,asc", partner))
                .bodyJson()
                .extractingPath("$.data.items[0].id")
                .isEqualTo(overdue);
        assertThat(fixtures.get(operator, LOAN + "?sort=partner,asc")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    private MvcTestResult create(String body) {
        return fixtures.post(operator, LOAN, body);
    }

    private String borrow(int quantity) {
        return body("IN", false, product, quantity, null);
    }

    private String lend(int quantity) {
        return """
                {"direction":"OUT","partnerId":"%s","settlementMethod":"RETURN_ORIGINAL","reviewerId":"%s",
                 "lines":[{"productId":"%s","quantity":%d}]}
                """.formatted(partner, approverId, product, quantity);
    }

    private String borrowTwo(UUID other) {
        return """
                {"direction":"IN","partnerId":"%s","settlementMethod":"IN_KIND",
                 "lines":[{"productId":"%s","quantity":3},{"productId":"%s","quantity":2}]}
                """.formatted(partner, product, other);
    }

    private String body(String direction, boolean preCutover, UUID productId, int quantity, UUID projectId) {
        return """
                {"direction":"%s","partnerId":"%s","settlementMethod":"IN_KIND","preCutover":%s,"projectId":%s,
                 "lines":[{"productId":"%s","quantity":%d}]}
                """.formatted(
                        direction,
                        partner,
                        preCutover,
                        projectId == null ? "null" : "\"" + projectId + "\"",
                        productId,
                        quantity);
    }

    private String update(int version, UUID productId, int quantity, String lineId) {
        return """
                {"partnerId":"%s","version":%d,"lines":[{"id":%s,"productId":"%s","quantity":%d}]}
                """.formatted(partner, version, lineId == null ? "null" : "\"" + lineId + "\"", productId, quantity);
    }

    private String dueDate(int version, String date) {
        return """
                {"dueDate":"%s","reason":"업체 요청","reviewerId":"%s","version":%d}
                """.formatted(date, approverId, version);
    }

    private MvcTestResult approvalRequest(String id, int version) {
        return fixtures.post(
                operator,
                LOAN + "/" + id + "/approval-request",
                "{\"reviewerId\":\"%s\",\"version\":%d}".formatted(approverId, version));
    }

    private MvcTestResult decide(String review, String action, String reason) {
        return fixtures.post(
                approver,
                "/api/v1/admin/review/" + review + "/" + action,
                "{\"version\":0,\"reason\":\"%s\"}".formatted(reason));
    }

    private MvcTestResult patch(Cookie session, String id, String body) {
        return mvc.patch()
                .uri(LOAN + "/{id}", id)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private MvcTestResult delete(Cookie session, String id, int version) {
        return mvc.delete()
                .uri(LOAN + "/{id}", id)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":%d}".formatted(version))
                .exchange();
    }

    private UUID project(String status) {
        return jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, status, created_by)
                        VALUES (:code, '대차 시험', :status, uuidv7()) RETURNING id
                        """)
                .param("code", newCode("L-"))
                .param("status", status)
                .query(UUID.class)
                .single();
    }
}
