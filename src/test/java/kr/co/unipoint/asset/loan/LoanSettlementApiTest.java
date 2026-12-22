package kr.co.unipoint.asset.loan;

import static kr.co.unipoint.asset.support.StockFixtures.newCode;
import static kr.co.unipoint.asset.support.StockFixtures.read;
import static kr.co.unipoint.asset.support.StockFixtures.today;
import static kr.co.unipoint.asset.support.TestLogins.xsrf;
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
 * 대차 정산: 차입 상환·반환·전환, 대여 회수·현물 회수·전환, 동급 모델 승인, 정산 기록, 처리 취소와 전환 취소 (API 목록 "대차 정산", 재고 원장 처리 규칙
 * 13.2·13.3, #40·#83·#89, INV-62·76, 점검 C13·C15).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LoanSettlementApiTest {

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
    Cookie adjuster;
    Cookie approver;
    UUID approverId;
    UUID partner;
    UUID product;
    UUID serial;
    UUID warehouse;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        viewer = logins.loginWithPermissions();
        operator = logins.loginWithPermissions("STOCK_OPERATE");
        adjuster = logins.loginWithPermissions("STOCK_OPERATE", "STOCK_ADJUST");
        approver = logins.loginWithPermissions("APPROVE");
        approverId = logins.idOf(approver);
        partner = fixtures.partner();
        product = fixtures.product(false);
        serial = fixtures.product(true);
        warehouse = fixtures.internalLocation();
        fixtures.cutover();
    }

    @Test
    void 권한이_없으면_정산하거나_정산을_취소할_수_없다() {
        Loan loan = borrow("IN_KIND", product, 1);

        assertThat(settle(viewer, loan, line(loan.line, 1, warehouse, null, null, null)))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.post(
                        viewer,
                        LOAN + "/" + loan.id + "/settlements/" + UUID.randomUUID() + "/cancel",
                        "{\"reason\":\"착오\"}"))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void INV76_차입_상환은_우리_재고를_보내고_상환_배정을_쓰며_모두_정산하면_정산_완료이고_취소하면_되돌린다() {
        Loan loan = borrow("IN_KIND", product, 2);
        receive(loan, 2, null);
        fixtures.open(adjuster, product, warehouse, 3, null);
        assertThat(fixtures.post(operator, "/api/v1/allocation", """
                        {"loanDocumentId":"%s","productId":"%s","ownerType":"OWN","quantity":1}
                        """.formatted(loan.id, product)))
                .hasStatus(HttpStatus.CREATED);

        MvcTestResult over = settle(operator, loan, line(loan.line, 3, warehouse, null, null, null));
        assertThat(over).bodyJson().extractingPath("$.code").isEqualTo("LOAN_EXCEEDS_REMAINING");
        assertThat(over)
                .bodyJson()
                .extractingPath("$.data.details.remainingQuantity")
                .isEqualTo(2);

        MvcTestResult settled = settle(operator, loan, line(loan.line, 2, warehouse, null, null, null));
        assertThat(settled).hasStatus(HttpStatus.CREATED);
        assertThat(settled)
                .bodyJson()
                .extractingPath("$.data.transaction.transactionType")
                .isEqualTo("LOAN_IN_REPAY");
        assertThat(fixtures.balance(product, warehouse, "AVAILABLE")).isEqualTo(1);
        assertThat(settledQuantity(loan.line)).isEqualTo(2);
        assertThat(status(loan.id)).isEqualTo("SETTLED");
        assertThat(allocationConsumed(loan.id)).isEqualTo(1);
        // 처리 상세는 소진한 차입 상환 배정의 대상 대차와 출처 대차 번호를 보인다
        String loanNo = read(fixtures.get(operator, LOAN + "/{id}", loan.id), "$.data.loanNo");
        MvcTestResult repayment = fixtures.get(
                operator, "/api/v1/inventory/stock-transaction/{id}", (String) read(settled, "$.data.transaction.id"));
        assertThat(repayment).bodyJson().extractingPath("$.data.source.label").isEqualTo(loanNo);
        assertThat(repayment)
                .bodyJson()
                .extractingPath("$.data.allocations[0].targetType")
                .isEqualTo("LOAN_REPAY");
        assertThat(repayment)
                .bodyJson()
                .extractingPath("$.data.allocations[0].loanDocument.loanNo")
                .isEqualTo(loanNo);

        MvcTestResult detail = fixtures.get(operator, LOAN + "/{id}", loan.id);
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.settlements[0].method")
                .isEqualTo("IN_KIND");
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.settlements[0].quantity")
                .isEqualTo(2);
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.settlements[0].transaction.transactionNo")
                .isNotNull();

        MvcTestResult again = settle(operator, loan, line(loan.line, 1, warehouse, null, null, null));
        assertThat(again).bodyJson().extractingPath("$.code").isEqualTo("LOAN_STATE_INVALID");

        String transaction = read(settled, "$.data.transaction.id");
        assertThat(reverse(transaction)).hasStatus(HttpStatus.CREATED);
        assertThat(fixtures.balance(product, warehouse, "AVAILABLE")).isEqualTo(3);
        assertThat(settledQuantity(loan.line)).isZero();
        assertThat(status(loan.id)).isEqualTo("OPEN");
        assertThat(allocationConsumed(loan.id)).isZero();
        assertThat(fixtures.get(operator, LOAN + "/{id}", loan.id))
                .bodyJson()
                .extractingPath("$.data.settlements[0].status")
                .isEqualTo("CANCELLED");
        assertThat(fixtures.get(operator, "/api/v1/inventory/stock-transaction?sourceId={id}", loan.id))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(3);
    }

    @Test
    void 차입_반환은_받은_장비만_돌려보내고_장비는_이전되며_취소하면_다시_들어온다() {
        Loan loan = borrow("RETURN_ORIGINAL", serial, 1);
        String serialNo = newCode("R");
        receive(loan, 1, "[{\"serialNo\":\"%s\"}]".formatted(serialNo));
        UUID equipment = equipmentOf(serialNo);
        String own = newCode("N");
        fixtures.open(adjuster, serial, warehouse, 1, "[{\"serialNo\":\"%s\"}]".formatted(own));
        assertThat(fixtures.get(viewer, "/api/v1/equipment?productId={p}&loanLineId={l}", serial, loan.line))
                .bodyJson()
                .extractingPath("$.data.items[*].serialNo")
                .isEqualTo(List.of(serialNo));

        MvcTestResult notThisLoan = settle(
                operator, loan, line(loan.line, 1, warehouse, null, "[\"%s\"]".formatted(equipmentOf(own)), null));
        assertThat(notThisLoan)
                .bodyJson()
                .extractingPath("$.data.errors[0].code")
                .isEqualTo("LOAN_MISMATCH");

        MvcTestResult returned =
                settle(operator, loan, line(loan.line, 1, warehouse, null, "[\"%s\"]".formatted(equipment), null));
        assertThat(returned).hasStatus(HttpStatus.CREATED);
        assertThat(returned)
                .bodyJson()
                .extractingPath("$.data.transaction.transactionType")
                .isEqualTo("LOAN_IN_RETURN");
        assertThat(column(equipment, "status")).isEqualTo("TRANSFERRED_OUT");
        assertThat(column(equipment, "current_location_id")).isNull();
        assertThat(thirdParty(serial, warehouse)).isZero();
        assertThat(fixtures.get(operator, LOAN + "/{id}", loan.id))
                .bodyJson()
                .extractingPath("$.data.settlements[0].equipment.serialNo")
                .isEqualTo(serialNo);

        assertThat(reverse(read(returned, "$.data.transaction.id"))).hasStatus(HttpStatus.CREATED);
        assertThat(column(equipment, "status")).isEqualTo("IN_STOCK");
        assertThat(column(equipment, "current_location_id")).isEqualTo(warehouse.toString());
        assertThat(thirdParty(serial, warehouse)).isEqualTo(1);
        assertThat(settledQuantity(loan.line)).isZero();
    }

    @Test
    void 차입_전환은_매입_문서로_소유를_바꾸고_내보낸_것은_수량만_전환하며_그_전환은_따로_취소한다() {
        Loan loan = borrow("CONVERT", product, 3);
        receive(loan, 3, null);
        UUID purchase = tradeDocument("PURCHASE", partner);
        UUID purchaseLine = tradeLine(purchase, product, 3);

        MvcTestResult noDocument = settle(operator, loan, line(loan.line, 2, warehouse, null, null, null));
        assertThat(noDocument)
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("tradeDocumentId");
        UUID otherPartner = tradeDocument("PURCHASE", fixtures.partner());
        MvcTestResult wrongPartner = settle(
                operator,
                loan,
                otherPartner,
                line(loan.line, 2, warehouse, null, null, tradeLine(otherPartner, product, 3)));
        assertThat(wrongPartner)
                .bodyJson()
                .extractingPath("$.data.errors[0].code")
                .isEqualTo("PARTNER_MISMATCH");

        MvcTestResult converted =
                settle(operator, loan, purchase, line(loan.line, 2, warehouse, null, null, purchaseLine));
        assertThat(converted).hasStatus(HttpStatus.CREATED);
        assertThat(converted)
                .bodyJson()
                .extractingPath("$.data.transaction.transactionType")
                .isEqualTo("OWNERSHIP_TRANSFER");
        assertThat(fixtures.balance(product, warehouse, "AVAILABLE")).isEqualTo(2);
        assertThat(thirdParty(product, warehouse)).isEqualTo(1);
        assertThat(fulfilled(purchaseLine)).isEqualTo(2);
        assertThat(fixtures.get(operator, LOAN + "/{id}", loan.id))
                .bodyJson()
                .extractingPath("$.data.convertedTradeDocument.id")
                .isEqualTo(purchase.toString());

        UUID another = tradeDocument("PURCHASE", partner);
        MvcTestResult otherDocument =
                settle(operator, loan, another, line(loan.line, 1, null, null, null, tradeLine(another, product, 1)));
        assertThat(otherDocument)
                .bodyJson()
                .extractingPath("$.data.errors[0].code")
                .isEqualTo("NOT_ALLOWED");

        MvcTestResult outOfStock = settle(operator, loan, purchase, line(loan.line, 1, null, null, null, purchaseLine));
        assertThat(outOfStock).hasStatus(HttpStatus.CREATED);
        assertThat(outOfStock).bodyJson().extractingPath("$.data.transaction").isNull();
        assertThat(thirdParty(product, warehouse)).isEqualTo(1);
        assertThat(fulfilled(purchaseLine)).isEqualTo(3);
        assertThat(status(loan.id)).isEqualTo("SETTLED");

        String ledgerSettlement = read(converted, "$.data.settlementIds[0]");
        MvcTestResult useReversal = cancel(loan, ledgerSettlement);
        assertThat(useReversal).bodyJson().extractingPath("$.code").isEqualTo("REVERSAL_NOT_ALLOWED");

        String quantityOnly = read(outOfStock, "$.data.settlementIds[0]");
        MvcTestResult cancelled = cancel(loan, quantityOnly);
        assertThat(cancelled).hasStatus(HttpStatus.OK);
        assertThat(cancelled).bodyJson().extractingPath("$.data.status").isEqualTo("OPEN");
        assertThat(settledQuantity(loan.line)).isEqualTo(2);
        assertThat(fulfilled(purchaseLine)).isEqualTo(2);
        assertThat(cancel(loan, quantityOnly))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("LOAN_STATE_INVALID");

        assertThat(reverse(read(converted, "$.data.transaction.id"))).hasStatus(HttpStatus.CREATED);
        assertThat(thirdParty(product, warehouse)).isEqualTo(3);
        assertThat(fulfilled(purchaseLine)).isZero();
        assertThat(settledQuantity(loan.line)).isZero();
    }

    @Test
    void 전환_정산을_모두_취소하면_거래_문서_연결이_풀려_다른_문서로_다시_전환한다() {
        Loan loan = borrow("CONVERT", product, 3);
        receive(loan, 3, null);
        UUID wrong = tradeDocument("PURCHASE", partner);
        UUID wrongLine = tradeLine(wrong, product, 3);
        UUID right = tradeDocument("PURCHASE", partner);
        UUID rightLine = tradeLine(right, product, 3);
        String moved = read(
                settle(operator, loan, wrong, line(loan.line, 1, warehouse, null, null, wrongLine)),
                "$.data.transaction.id");
        String quantityOnly = read(
                settle(operator, loan, wrong, line(loan.line, 1, null, null, null, wrongLine)),
                "$.data.settlementIds[0]");

        // 전환이 하나라도 남아 있으면 연결도 남는다
        assertThat(cancel(loan, quantityOnly)).hasStatus(HttpStatus.OK);
        assertThat(converted(loan.id)).isEqualTo(wrong);
        assertThat(reverse(moved)).hasStatus(HttpStatus.CREATED);
        assertThat(converted(loan.id)).isNull();

        String last = read(
                settle(operator, loan, right, line(loan.line, 1, null, null, null, rightLine)),
                "$.data.settlementIds[0]");
        assertThat(converted(loan.id)).isEqualTo(right);
        assertThat(cancel(loan, last)).hasStatus(HttpStatus.OK);
        assertThat(converted(loan.id)).isNull();

        // 풀린 문서는 다른 대차의 전환에 쓸 수 있다
        Loan other = borrow("CONVERT", product, 1);
        receive(other, 1, null);
        assertThat(settle(operator, other, wrong, line(other.line, 1, null, null, null, wrongLine)))
                .hasStatus(HttpStatus.CREATED);
    }

    @Test
    void 정산한_만큼으로_수량을_줄이거나_남은_품목을_빼면_정산_완료가_된다() {
        Loan loan = borrow("RETURN_ORIGINAL", product, 5);
        receive(loan, 3, null);
        assertThat(settle(operator, loan, line(loan.line, 2, warehouse, null, null, null)))
                .hasStatus(HttpStatus.CREATED);
        assertThat(change(loan, 3)).hasStatus(HttpStatus.OK);
        assertThat(status(loan.id)).isEqualTo("OPEN");

        assertThat(change(loan, 5)).hasStatus(HttpStatus.OK);
        MvcTestResult returned = settle(operator, loan, line(loan.line, 1, warehouse, null, null, null));
        assertThat(returned).hasStatus(HttpStatus.CREATED);
        assertThat(status(loan.id)).isEqualTo("OPEN");
        assertThat(change(loan, 3)).hasStatus(HttpStatus.OK);
        assertThat(status(loan.id)).isEqualTo("SETTLED");

        // 정산을 취소하면 다시 진행 중이다
        assertThat(reverse(read(returned, "$.data.transaction.id"))).hasStatus(HttpStatus.CREATED);
        assertThat(status(loan.id)).isEqualTo("OPEN");
    }

    @Test
    void 차입_전환한_장비는_자사_소유가_되고_취소하면_빌려준_업체_소유로_돌아간다() {
        Loan loan = borrow("CONVERT", serial, 1);
        String serialNo = newCode("C");
        receive(loan, 1, "[{\"serialNo\":\"%s\"}]".formatted(serialNo));
        UUID equipment = equipmentOf(serialNo);
        UUID purchase = tradeDocument("PURCHASE", partner);

        MvcTestResult converted = settle(
                operator,
                loan,
                purchase,
                line(loan.line, 1, warehouse, null, "[\"%s\"]".formatted(equipment), tradeLine(purchase, serial, 1)));
        assertThat(converted).hasStatus(HttpStatus.CREATED);
        assertThat(column(equipment, "owner_type")).isEqualTo("OWN");
        assertThat(column(equipment, "owner_partner_id")).isNull();

        assertThat(reverse(read(converted, "$.data.transaction.id"))).hasStatus(HttpStatus.CREATED);
        assertThat(column(equipment, "owner_type")).isEqualTo("THIRD_PARTY");
        assertThat(column(equipment, "owner_partner_id")).isEqualTo(partner.toString());
    }

    @Test
    void 대여_회수는_내보낸_장비를_검수_대기로_받는다() {
        String serialNo = newCode("O");
        fixtures.open(adjuster, serial, warehouse, 1, "[{\"serialNo\":\"%s\"}]".formatted(serialNo));
        UUID equipment = equipmentOf(serialNo);
        Loan loan = lend("RETURN_ORIGINAL", serial, 1);
        UUID loanOut = loanOut(partner);
        issue(loan, loanOut, "[\"%s\"]".formatted(equipment));

        MvcTestResult noTarget =
                settle(operator, loan, line(loan.line, 1, loanOut, null, "[\"%s\"]".formatted(equipment), null));
        assertThat(noTarget).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("lines[0].toLocationId");

        MvcTestResult returned =
                settle(operator, loan, line(loan.line, 1, loanOut, warehouse, "[\"%s\"]".formatted(equipment), null));
        assertThat(returned).hasStatus(HttpStatus.CREATED);
        assertThat(returned)
                .bodyJson()
                .extractingPath("$.data.transaction.transactionType")
                .isEqualTo("LOAN_OUT_RETURN");
        assertThat(fixtures.balance(serial, loanOut, "AVAILABLE")).isZero();
        assertThat(fixtures.balance(serial, warehouse, "INSPECTION")).isEqualTo(1);
        assertThat(column(equipment, "current_location_id")).isEqualTo(warehouse.toString());
        assertThat(status(loan.id)).isEqualTo("SETTLED");
    }

    @Test
    void 대여_현물_회수는_새_장비를_받고_내보낸_장비는_이전된다() {
        String serialNo = newCode("O");
        fixtures.open(adjuster, serial, warehouse, 1, "[{\"serialNo\":\"%s\"}]".formatted(serialNo));
        UUID equipment = equipmentOf(serialNo);
        Loan loan = lend("IN_KIND", serial, 1);
        UUID loanOut = loanOut(partner);
        issue(loan, loanOut, "[\"%s\"]".formatted(equipment));
        String received = newCode("S");

        MvcTestResult settled = fixtures.post(operator, LOAN + "/" + loan.id + "/settle", """
                {"businessDate":"%s","lines":[{"loanLineId":"%s","quantity":1,"fromLocationId":"%s",
                 "toLocationId":"%s","equipmentIds":["%s"],"serialNos":["%s"]}]}
                """.formatted(
                        today(), loan.line, loanOut, warehouse, equipment, received));
        assertThat(settled).hasStatus(HttpStatus.CREATED);
        assertThat(settled)
                .bodyJson()
                .extractingPath("$.data.transaction.transactionType")
                .isEqualTo("LOAN_OUT_SETTLE");
        assertThat(column(equipment, "status")).isEqualTo("TRANSFERRED_OUT");
        UUID newEquipment = equipmentOf(received);
        assertThat(column(newEquipment, "current_location_id")).isEqualTo(warehouse.toString());
        assertThat(column(newEquipment, "owner_type")).isEqualTo("OWN");
        assertThat(fixtures.balance(serial, warehouse, "INSPECTION")).isEqualTo(1);

        String transaction = read(settled, "$.data.transaction.id");
        String lineId = read(settled, "$.data.transaction.lines[0].id");
        MvcTestResult partial = fixtures.post(
                operator,
                "/api/v1/inventory/stock-transaction/%s/reversal".formatted(transaction),
                "{\"reason\":\"현물 회수 일부\",\"lineIds\":[\"%s\"]}".formatted(lineId));
        assertThat(partial).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(partial).bodyJson().extractingPath("$.data.details.reason").isEqualTo("WHOLE_TRANSACTION_ONLY");
    }

    @Test
    void 대여_전환은_매출_문서로_내보낸_것을_판다() {
        fixtures.open(adjuster, product, warehouse, 2, null);
        Loan loan = lend("CONVERT", product, 2);
        UUID loanOut = loanOut(partner);
        issue(loan, loanOut, null);
        UUID sales = tradeDocument("SALES", partner);
        UUID salesLine = tradeLine(sales, product, 2);

        MvcTestResult purchaseInstead = settle(
                operator, loan, tradeDocument("PURCHASE", partner), line(loan.line, 2, loanOut, null, null, salesLine));
        assertThat(purchaseInstead)
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("tradeDocumentId");

        MvcTestResult converted = settle(operator, loan, sales, line(loan.line, 2, loanOut, null, null, salesLine));
        assertThat(converted).hasStatus(HttpStatus.CREATED);
        assertThat(converted)
                .bodyJson()
                .extractingPath("$.data.transaction.transactionType")
                .isEqualTo("OWNERSHIP_TRANSFER");
        assertThat(fixtures.balance(product, loanOut, "AVAILABLE")).isZero();
        assertThat(fulfilled(salesLine)).isEqualTo(2);
        assertThat(status(loan.id)).isEqualTo("SETTLED");
    }

    private record Loan(UUID id, UUID line) {}

    private Loan borrow(String method, UUID productId, int quantity) {
        return create("""
                {"direction":"IN","partnerId":"%s","settlementMethod":"%s","lines":[{"productId":"%s","quantity":%d}]}
                """.formatted(partner, method, productId, quantity));
    }

    private Loan lend(String method, UUID productId, int quantity) {
        Loan loan = create("""
                {"direction":"OUT","partnerId":"%s","settlementMethod":"%s","reviewerId":"%s",
                 "lines":[{"productId":"%s","quantity":%d}]}
                """.formatted(partner, method, approverId, productId, quantity));
        fixtures.set("loan.loan_documents", loan.id, "approval_status = 'APPROVED'");
        return loan;
    }

    @Test
    void INV62_차입_상환_동급_모델은_승인_대기로_두고_승인하면_그날_우리_재고를_보낸다() {
        Loan loan = borrow("IN_KIND", product, 2);
        receive(loan, 2, null);
        UUID alternative = fixtures.product(false);
        fixtures.open(adjuster, alternative, warehouse, 3, null);
        String equivalentLine = """
                {"loanLineId":"%s","quantity":1,"fromLocationId":"%s","settledProductId":"%s"}""".formatted(loan.line, warehouse, alternative);

        MvcTestResult noReviewer = settle(operator, loan, equivalentLine);
        assertThat(noReviewer)
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("reviewerId");

        MvcTestResult requested = settleWithReviewer(loan, equivalentLine);
        assertThat(requested).hasStatus(HttpStatus.CREATED);
        assertThat(requested).bodyJson().extractingPath("$.data.transaction").isNull();
        String review = read(requested, "$.data.reviewRequestId");
        assertThat(review).isNotNull();
        // 승인자가 무엇을 무엇으로 바꾸는지 본다
        assertThat(jdbc.sql("SELECT summary FROM admin.review_requests WHERE id = :id")
                        .param("id", UUID.fromString(review))
                        .query(String.class)
                        .single())
                .contains(" → ")
                .endsWith(" ×1");
        assertThat(settledQuantity(loan.line)).isZero();
        assertThat(fixtures.balance(alternative, warehouse, "AVAILABLE")).isEqualTo(3);
        MvcTestResult detail = fixtures.get(operator, LOAN + "/{id}", loan.id);
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.settlements[0].status")
                .isEqualTo("PENDING_APPROVAL");
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.settlements[0].product.id")
                .isEqualTo(alternative.toString());

        // 승인 대기 수량은 정산할 수 있는 수량에서 빠지고, 대기 중에는 다른 동급 모델 요청을 받지 않는다
        MvcTestResult over = settle(operator, loan, line(loan.line, 2, warehouse, null, null, null));
        assertThat(over)
                .bodyJson()
                .extractingPath("$.data.details.remainingQuantity")
                .isEqualTo(1);
        assertThat(settleWithReviewer(loan, equivalentLine))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("LOAN_STATE_INVALID");

        assertThat(decide(review, "approve")).hasStatus(HttpStatus.OK);
        assertThat(settledQuantity(loan.line)).isEqualTo(1);
        assertThat(fixtures.balance(alternative, warehouse, "AVAILABLE")).isEqualTo(2);
        MvcTestResult approved = fixtures.get(operator, LOAN + "/{id}", loan.id);
        assertThat(approved)
                .bodyJson()
                .extractingPath("$.data.settlements[0].status")
                .isEqualTo("POSTED");
        assertThat(approved)
                .bodyJson()
                .extractingPath("$.data.settlements[0].transaction.transactionNo")
                .isNotNull();
        assertThat(jdbc.sql("SELECT pending_settlement IS NULL FROM loan.loan_documents WHERE id = :id")
                        .param("id", loan.id)
                        .query(Boolean.class)
                        .single())
                .isTrue();
    }

    @Test
    void 대여_현물_회수_동급_모델은_반려하면_그대로이고_승인하면_그_제품을_새_장비로_받는다() {
        String serialNo = newCode("Q");
        fixtures.open(adjuster, serial, warehouse, 1, "[{\"serialNo\":\"%s\"}]".formatted(serialNo));
        UUID equipment = equipmentOf(serialNo);
        Loan loan = lend("IN_KIND", serial, 1);
        UUID loanOut = loanOut(partner);
        issue(loan, loanOut, "[\"%s\"]".formatted(equipment));
        UUID alternative = fixtures.product(true);
        String received = newCode("W");
        String equivalentLine = """
                {"loanLineId":"%s","quantity":1,"fromLocationId":"%s","toLocationId":"%s","equipmentIds":["%s"],
                 "serialNos":["%s"],"settledProductId":"%s"}""".formatted(loan.line, loanOut, warehouse, equipment, received, alternative);

        MvcTestResult noSerial = settleWithReviewer(
                loan, equivalentLine.replace("\"serialNos\":[\"%s\"]".formatted(received), "\"serialNos\":[]"));
        assertThat(noSerial).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("lines[0].serialNos");

        MvcTestResult first = settleWithReviewer(loan, equivalentLine);
        assertThat(first).hasStatus(HttpStatus.CREATED);
        assertThat(decide(read(first, "$.data.reviewRequestId"), "reject")).hasStatus(HttpStatus.OK);
        assertThat(column(equipment, "status")).isEqualTo("LOANED_OUT");
        assertThat(settledQuantity(loan.line)).isZero();
        assertThat(fixtures.get(operator, LOAN + "/{id}", loan.id))
                .bodyJson()
                .extractingPath("$.data.settlements[0].status")
                .isEqualTo("REJECTED");

        // RL4: 요청한 사람이 거두면 기록은 거둠으로 남고 다시 요청할 수 있다.
        MvcTestResult held = settleWithReviewer(loan, equivalentLine);
        String heldReview = read(held, "$.data.reviewRequestId");
        assertThat(fixtures.post(operator, "/api/v1/admin/review/" + heldReview + "/withdraw", "{\"version\":0}"))
                .hasStatus(HttpStatus.OK);
        MvcTestResult afterWithdraw = fixtures.get(operator, LOAN + "/{id}", loan.id);
        assertThat(afterWithdraw)
                .bodyJson()
                .extractingPath("$.data.settlements[1].status")
                .isEqualTo("WITHDRAWN");
        assertThat(afterWithdraw)
                .bodyJson()
                .extractingPath("$.data.settlements[1].reviewRequestId")
                .isEqualTo(heldReview);
        assertThat(column(equipment, "status")).isEqualTo("LOANED_OUT");

        MvcTestResult second = settleWithReviewer(loan, equivalentLine);
        assertThat(decide(read(second, "$.data.reviewRequestId"), "approve")).hasStatus(HttpStatus.OK);
        assertThat(fixtures.get(operator, LOAN + "/{id}", loan.id))
                .bodyJson()
                .extractingPath("$.data.settlements[2].reviewRequestId")
                .isEqualTo(read(second, "$.data.reviewRequestId"));
        assertThat(column(equipment, "status")).isEqualTo("TRANSFERRED_OUT");
        UUID newEquipment = equipmentOf(received);
        assertThat(column(newEquipment, "product_id")).isEqualTo(alternative.toString());
        assertThat(fixtures.balance(alternative, warehouse, "INSPECTION")).isEqualTo(1);
        assertThat(fixtures.balance(serial, warehouse, "INSPECTION")).isZero();
        assertThat(status(loan.id)).isEqualTo("SETTLED");
    }

    @Test
    void 동급_모델은_현물_정산에서만_고른다() {
        Loan loan = borrow("RETURN_ORIGINAL", product, 1);
        receive(loan, 1, null);
        MvcTestResult result = settleWithReviewer(loan, """
                {"loanLineId":"%s","quantity":1,"fromLocationId":"%s","settledProductId":"%s"}""".formatted(loan.line, warehouse, fixtures.product(false)));
        assertThat(result).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("lines[0].settledProductId");
    }

    private MvcTestResult settleWithReviewer(Loan loan, String line) {
        return fixtures.post(operator, LOAN + "/" + loan.id + "/settle", """
                {"businessDate":"%s","reviewerId":"%s","lines":[%s]}""".formatted(today(), approverId, line));
    }

    private MvcTestResult decide(String review, String action) {
        return fixtures.post(approver, "/api/v1/admin/review/" + review + "/" + action, """
                {"version":0,"reason":"동급 모델 검토"}""");
    }

    private Loan create(String body) {
        MvcTestResult result = fixtures.post(operator, LOAN, body);
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return new Loan(
                UUID.fromString(read(result, "$.data.id")), UUID.fromString(read(result, "$.data.lines[0].id")));
    }

    private void receive(Loan loan, int quantity, String serials) {
        assertThat(fixtures.post(operator, LOAN + "/" + loan.id + "/receive", """
                        {"businessDate":"%s","locationId":"%s",
                         "lines":[{"loanLineId":"%s","stockCondition":"AVAILABLE","quantity":%d,"serials":%s}]}
                        """.formatted(
                                today(), warehouse, loan.line, quantity, serials)))
                .hasStatus(HttpStatus.CREATED);
    }

    private void issue(Loan loan, UUID loanOut, String equipmentIds) {
        int quantity = jdbc.sql("SELECT quantity FROM loan.loan_lines WHERE id = :id")
                .param("id", loan.line)
                .query(Integer.class)
                .single();
        assertThat(fixtures.post(operator, LOAN + "/" + loan.id + "/issue", """
                        {"businessDate":"%s","toLocationId":"%s",
                         "lines":[{"loanLineId":"%s","fromLocationId":"%s","quantity":%d,"equipmentIds":%s}]}
                        """.formatted(
                                today(), loanOut, loan.line, warehouse, quantity, equipmentIds)))
                .hasStatus(HttpStatus.CREATED);
    }

    private static String line(UUID loanLine, int quantity, UUID from, UUID to, String equipmentIds, UUID tradeLine) {
        return """
                {"loanLineId":"%s","quantity":%d,"fromLocationId":%s,"toLocationId":%s,"equipmentIds":%s,
                 "tradeLineId":%s}""".formatted(loanLine, quantity, quote(from), quote(to), equipmentIds, quote(tradeLine));
    }

    private MvcTestResult settle(Cookie session, Loan loan, String line) {
        return fixtures.post(session, LOAN + "/" + loan.id + "/settle", """
                {"businessDate":"%s","lines":[%s]}""".formatted(today(), line));
    }

    private MvcTestResult settle(Cookie session, Loan loan, UUID tradeDocument, String line) {
        return fixtures.post(session, LOAN + "/" + loan.id + "/settle", """
                {"businessDate":"%s","tradeDocumentId":"%s","lines":[%s]}""".formatted(today(), tradeDocument, line));
    }

    private MvcTestResult cancel(Loan loan, String settlementId) {
        return fixtures.post(
                operator, LOAN + "/" + loan.id + "/settlements/" + settlementId + "/cancel", "{\"reason\":\"착오\"}");
    }

    private MvcTestResult reverse(String transaction) {
        return fixtures.post(
                operator,
                "/api/v1/inventory/stock-transaction/%s/reversal".formatted(transaction),
                "{\"reason\":\"잘못 정산\"}");
    }

    /** 그 업체의 대여처 위치. */
    private UUID loanOut(UUID partnerId) {
        return jdbc.sql("""
                        INSERT INTO warehouse.locations (location_code, location_name, location_type, partner_id, created_by)
                        VALUES (:code, :code, 'LOAN_OUT', :partnerId, uuidv7()) RETURNING id
                        """)
                .param("code", newCode("X"))
                .param("partnerId", partnerId)
                .query(UUID.class)
                .single();
    }

    private UUID tradeDocument(String type, UUID partnerId) {
        UUID project =
                jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, created_by)
                        VALUES (:code, '대차 정산 시험', uuidv7()) RETURNING id
                        """).param("code", newCode("S-")).query(UUID.class).single();
        return jdbc.sql("""
                        INSERT INTO project.trade_documents
                            (project_id, trade_type, partner_id, document_no, document_date, status, created_by)
                        VALUES (:project, :type, :partner, :no, CURRENT_DATE, 'CONFIRMED', uuidv7()) RETURNING id
                        """)
                .param("project", project)
                .param("type", type)
                .param("partner", partnerId)
                .param("no", newCode("TD-"))
                .query(UUID.class)
                .single();
    }

    private UUID tradeLine(UUID document, UUID productId, int quantity) {
        return jdbc.sql("""
                        INSERT INTO project.trade_lines (document_id, line_no, product_id, quantity, created_by)
                        VALUES (:document, 1, :product, :quantity, uuidv7()) RETURNING id
                        """)
                .param("document", document)
                .param("product", productId)
                .param("quantity", quantity)
                .query(UUID.class)
                .single();
    }

    private int fulfilled(UUID tradeLine) {
        return jdbc.sql("SELECT fulfilled_quantity FROM project.trade_lines WHERE id = :id")
                .param("id", tradeLine)
                .query(Integer.class)
                .single();
    }

    private int settledQuantity(UUID line) {
        return jdbc.sql("SELECT settled_quantity FROM loan.loan_lines WHERE id = :id")
                .param("id", line)
                .query(Integer.class)
                .single();
    }

    /** 수량만 바꾼다. */
    private MvcTestResult change(Loan loan, int quantity) {
        int version = jdbc.sql("SELECT version FROM loan.loan_documents WHERE id = :id")
                .param("id", loan.id)
                .query(Integer.class)
                .single();
        return mvc.patch()
                .uri(LOAN + "/{id}", loan.id)
                .cookie(operator)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"version":%d,"partnerId":"%s","lines":[{"id":"%s","productId":"%s","quantity":%d}]}
                        """.formatted(version, partner, loan.line, product, quantity))
                .exchange();
    }

    private UUID converted(UUID loan) {
        return jdbc.sql("SELECT converted_trade_document_id FROM loan.loan_documents WHERE id = :id")
                .param("id", loan)
                .query((rs, rowNum) -> rs.getObject(1, UUID.class))
                .list()
                .getFirst();
    }

    private String status(UUID loan) {
        return jdbc.sql("SELECT status FROM loan.loan_documents WHERE id = :id")
                .param("id", loan)
                .query(String.class)
                .single();
    }

    private int allocationConsumed(UUID loan) {
        return jdbc.sql(
                        "SELECT coalesce(sum(consumed_quantity), 0) FROM allocation.allocations WHERE loan_document_id = :id")
                .param("id", loan)
                .query(Integer.class)
                .single();
    }

    private int thirdParty(UUID productId, UUID location) {
        return jdbc.sql("""
                        SELECT coalesce(sum(quantity), 0) FROM inventory.stock_balances
                        WHERE product_id = :p AND location_id = :l AND owner_type = 'THIRD_PARTY' AND owner_partner_id = :o
                        """)
                .param("p", productId)
                .param("l", location)
                .param("o", partner)
                .query(Integer.class)
                .single();
    }

    private UUID equipmentOf(String serialNo) {
        return jdbc.sql("SELECT id FROM equipment.equipment WHERE serial_no = :s")
                .param("s", serialNo)
                .query(UUID.class)
                .single();
    }

    private String column(UUID equipment, String column) {
        return jdbc.sql("SELECT " + column + "::text FROM equipment.equipment WHERE id = :id")
                .param("id", equipment)
                .query((rs, rowNum) -> rs.getString(1))
                .list()
                .getFirst();
    }

    private static String quote(UUID value) {
        return value == null ? "null" : "\"" + value + "\"";
    }
}
