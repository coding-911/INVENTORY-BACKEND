package kr.co.unipoint.asset.loan;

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

/** 정산 방식 바꾸기 (API 목록 "정산 방식 바꾸기", 재고 원장 처리 규칙 13.9, INV-40). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LoanSettlementMethodApiTest {

    private static final String LOAN = "/api/v1/loan";

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    StockFixtures fixtures;
    Cookie operator;
    Cookie corrector;
    Cookie adjuster;
    UUID partner;
    UUID product;
    UUID serial;
    UUID warehouse;
    UUID approverId;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        TestLogins logins = new TestLogins(mvc, jdbc, passwordEncoder);
        operator = logins.loginWithPermissions("STOCK_OPERATE");
        corrector = logins.loginWithPermissions("STOCK_OPERATE", "RECORD_CORRECT");
        adjuster = logins.loginWithPermissions("STOCK_OPERATE", "STOCK_ADJUST");
        partner = fixtures.partner();
        product = fixtures.product(false);
        serial = fixtures.product(true);
        warehouse = fixtures.internalLocation();
        approverId = logins.idOf(logins.loginWithPermissions("APPROVE"));
        fixtures.cutover();
    }

    @Test
    void 정산_방식_바꾸기는_재고_처리와_기록_정정_권한이_모두_있어야_한다() {
        Loan loan = borrow("IN_KIND", product, 1);
        assertThat(change(operator, loan, "CONVERT", "")).hasStatus(HttpStatus.FORBIDDEN);

        MvcTestResult changed = change(corrector, loan, "CONVERT", "");
        assertThat(changed).hasStatus(HttpStatus.OK);
        assertThat(changed).bodyJson().extractingPath("$.data.settlementMethod").isEqualTo("CONVERT");
        assertThat(lastChange(loan)).isEqualTo("IN_KIND→CONVERT:고객이 계속 씀");

        MvcTestResult same = change(corrector, loan, "CONVERT", "");
        assertThat(same).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("UNCHANGED");
    }

    @Test
    void INV40_원물_반환_차입을_현물로_바꾸면_임시_설치된_장비가_같은_트랜잭션에서_납품된다() {
        Loan loan = borrow("RETURN_ORIGINAL", serial, 2);
        String installedNo = newCode("T");
        String keptNo = newCode("T");
        receive(loan, 2, "[{\"serialNo\":\"%s\"},{\"serialNo\":\"%s\"}]".formatted(installedNo, keptNo));
        UUID installed = equipmentOf(installedNo);
        UUID site = fixtures.externalLocation("CUSTOMER_SITE");
        UUID sales = salesDocument();
        UUID salesLine = tradeLine(sales, serial, 1);
        tempInstall(loan, site, serial, "[\"%s\"]".formatted(installed));

        MvcTestResult missing = change(corrector, loan, "IN_KIND", "");
        assertThat(missing).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(missing)
                .bodyJson()
                .extractingPath("$.data.details.missing[0]")
                .isEqualTo(installed.toString());
        MvcTestResult notInstalled =
                change(corrector, loan, "IN_KIND", delivery(sales, salesLine, site, equipmentOf(keptNo)));
        assertThat(notInstalled)
                .bodyJson()
                .extractingPath("$.data.details.notInstalled[0]")
                .isEqualTo(equipmentOf(keptNo).toString());

        MvcTestResult changed = change(corrector, loan, "IN_KIND", delivery(sales, salesLine, site, installed));
        assertThat(changed).hasStatus(HttpStatus.OK);
        assertThat(changed).bodyJson().extractingPath("$.data.settlementMethod").isEqualTo("IN_KIND");
        assertThat(column(installed, "status")).isEqualTo("DELIVERED");
        assertThat(column(equipmentOf(keptNo), "status")).isEqualTo("IN_STOCK");
        assertThat(thirdParty(serial, site)).isZero();
        assertThat(fulfilled(salesLine)).isEqualTo(1);
        UUID transaction = siteDelivery(sales);
        assertThat(jdbc.sql("SELECT transaction_type FROM inventory.stock_transactions WHERE id = :id")
                        .param("id", transaction)
                        .query(String.class)
                        .single())
                .isEqualTo("ISSUE");

        // 납품을 취소하면 다시 임시 설치로 돌아가고, ③으로 되돌릴 수 있다
        assertThat(fixtures.post(
                        operator,
                        "/api/v1/inventory/stock-transaction/%s/reversal".formatted(transaction),
                        "{\"reason\":\"잘못 바꿈\"}"))
                .hasStatus(HttpStatus.CREATED);
        assertThat(column(installed, "status")).isEqualTo("TEMP_INSTALLED");
        assertThat(change(corrector, loan, "RETURN_ORIGINAL", "")).hasStatus(HttpStatus.OK);
    }

    @Test
    void INV40_수량_제품도_고객사_현장에_남는_이_대차_재고가_있으면_바꿀_수_없다() {
        Loan loan = borrow("RETURN_ORIGINAL", product, 2);
        receive(loan, 2, null);
        UUID site = fixtures.externalLocation("CUSTOMER_SITE");
        tempInstall(loan, site, product, null);
        UUID sales = salesDocument();
        UUID salesLine = tradeLine(sales, product, 2);

        MvcTestResult remaining = change(corrector, loan, "CONVERT", "");
        assertThat(remaining).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(remaining)
                .bodyJson()
                .extractingPath("$.data.details.siteQuantity")
                .isEqualTo(1);
        assertThat(sameMethod(loan)).isEqualTo("RETURN_ORIGINAL");

        MvcTestResult changed = change(corrector, loan, "CONVERT", """
                ,"businessDate":"%s","tradeDocumentId":"%s",
                 "lines":[{"tradeLineId":"%s","locationId":"%s","quantity":1}]
                """.formatted(today(), sales, salesLine, site));
        assertThat(changed).hasStatus(HttpStatus.OK);
        assertThat(thirdParty(product, site)).isZero();
        assertThat(thirdParty(product, warehouse)).isEqualTo(1);
        assertThat(fulfilled(salesLine)).isEqualTo(1);
    }

    @Test
    void INV40_원물_반환으로_바꾸려면_받은_것이_모두_업체_재고에_있어야_한다() {
        Loan inKind = borrow("IN_KIND", serial, 1);
        String serialNo = newCode("B");
        receive(inKind, 1, "[{\"serialNo\":\"%s\"}]".formatted(serialNo));
        UUID sales = salesDocument();
        UUID salesLine = tradeLine(sales, serial, 1);
        assertThat(fixtures.post(operator, "/api/v1/delivery/issue", """
                {"businessDate":"%s","tradeDocumentId":"%s","lines":[{"tradeLineId":"%s","locationId":"%s",
                 "ownerType":"THIRD_PARTY","ownerPartnerId":"%s","quantity":1,"equipmentIds":["%s"]}]}
                """.formatted(
                                today(), sales, salesLine, warehouse, partner, equipmentOf(serialNo))))
                .hasStatus(HttpStatus.CREATED);
        MvcTestResult released = change(corrector, inKind, "RETURN_ORIGINAL", "");
        assertThat(released).bodyJson().extractingPath("$.code").isEqualTo("LOAN_NO_PERMANENT_DELIVERY");
        assertThat(released)
                .bodyJson()
                .extractingPath("$.data.details.equipmentIds[0]")
                .isEqualTo(equipmentOf(serialNo).toString());

        Loan direct = borrow("CONVERT", serial, 1);
        UUID directSales = salesDocument();
        UUID directLine = tradeLine(directSales, serial, 1, "DIRECT");
        assertThat(fixtures.post(operator, "/api/v1/delivery/direct", """
                {"salesDocumentId":"%s","deliveryDate":"%s","lines":[{"salesLineId":"%s","loanLineId":"%s",
                 "quantity":1,"serials":[{"serialNo":"%s"}]}]}
                """.formatted(
                                directSales, today(), directLine, direct.line, newCode("D"))))
                .hasStatus(HttpStatus.CREATED);
        assertThat(change(corrector, direct, "RETURN_ORIGINAL", ""))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("LOAN_NO_PERMANENT_DELIVERY");

        // 수량 제품: 업체 재고가 ③ 몫보다 적어지면 막는다
        Loan quantity = borrow("CONVERT", product, 1);
        receive(quantity, 1, null);
        UUID quantitySales = salesDocument();
        assertThat(fixtures.post(operator, "/api/v1/delivery/issue", """
                {"businessDate":"%s","tradeDocumentId":"%s","lines":[{"tradeLineId":"%s","locationId":"%s",
                 "ownerType":"THIRD_PARTY","ownerPartnerId":"%s","quantity":1}]}
                """.formatted(
                                today(), quantitySales, tradeLine(quantitySales, product, 1), warehouse, partner)))
                .hasStatus(HttpStatus.CREATED);
        MvcTestResult uncovered = change(corrector, quantity, "RETURN_ORIGINAL", "");
        assertThat(uncovered).bodyJson().extractingPath("$.code").isEqualTo("LOAN_NO_PERMANENT_DELIVERY");
        assertThat(sameMethod(quantity)).isEqualTo("CONVERT");

        Loan held = borrow("IN_KIND", product, 1);
        receive(held, 1, null);
        assertThat(change(corrector, held, "RETURN_ORIGINAL", "")).hasStatus(HttpStatus.OK);
    }

    @Test
    void INV43_정산했거나_상환_배정이_있으면_바꿀_수_없고_납품_전환은_원물_반환_차입에만_한다() {
        fixtures.open(adjuster, product, warehouse, 1, null);
        Loan allocated = borrow("IN_KIND", product, 1);
        assertThat(fixtures.post(operator, "/api/v1/allocation", """
                {"loanDocumentId":"%s","productId":"%s","ownerType":"OWN","quantity":1}
                """.formatted(allocated.id, product)))
                .hasStatus(HttpStatus.CREATED);
        MvcTestResult repay = change(corrector, allocated, "CONVERT", "");
        assertThat(repay).bodyJson().extractingPath("$.code").isEqualTo("LOAN_STATE_INVALID");
        assertThat(repay)
                .bodyJson()
                .extractingPath("$.data.details.repayAllocations")
                .isEqualTo(1);

        Loan settled = borrow("RETURN_ORIGINAL", product, 2);
        receive(settled, 2, null);
        assertThat(fixtures.post(
                        operator, LOAN + "/" + settled.id + "/settle", """
                {"businessDate":"%s","lines":[{"loanLineId":"%s","quantity":1,"fromLocationId":"%s"}]}
                """.formatted(today(), settled.line, warehouse)))
                .hasStatus(HttpStatus.CREATED);
        assertThat(change(corrector, settled, "IN_KIND", ""))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("LOAN_STATE_INVALID");

        Loan transfer = borrow("CONVERT", product, 1);
        MvcTestResult notAllowed = change(corrector, transfer, "IN_KIND", """
                ,"lines":[{"tradeLineId":"%s","locationId":"%s","quantity":1}]
                """.formatted(UUID.randomUUID(), warehouse));
        assertThat(notAllowed)
                .bodyJson()
                .extractingPath("$.data.errors[0].code")
                .isEqualTo("NOT_ALLOWED");

        Loan lent = create("""
                {"direction":"OUT","partnerId":"%s","settlementMethod":"RETURN_ORIGINAL","reviewerId":"%s",
                 "lines":[{"productId":"%s","quantity":1}]}
                """.formatted(partner, approverId, product));
        assertThat(change(corrector, lent, "CONVERT", "")).hasStatus(HttpStatus.OK);
    }

    private record Loan(UUID id, UUID line) {}

    private Loan borrow(String method, UUID productId, int quantity) {
        return create("""
                {"direction":"IN","partnerId":"%s","settlementMethod":"%s","lines":[{"productId":"%s","quantity":%d}]}
                """.formatted(partner, method, productId, quantity));
    }

    private Loan create(String body) {
        MvcTestResult result = fixtures.post(corrector, LOAN, body);
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return new Loan(
                UUID.fromString(read(result, "$.data.id")), UUID.fromString(read(result, "$.data.lines[0].id")));
    }

    private MvcTestResult change(Cookie session, Loan loan, String method, String extra) {
        int version = StockFixtures.<Integer>read(fixtures.get(corrector, LOAN + "/{id}", loan.id), "$.data.version");
        return fixtures.post(
                session, LOAN + "/" + loan.id + "/settlement-method", """
                {"settlementMethod":"%s","reason":"고객이 계속 씀","version":%d%s}
                """.formatted(method, version, extra));
    }

    private static String delivery(UUID sales, UUID salesLine, UUID site, UUID equipment) {
        return """
                ,"businessDate":"%s","tradeDocumentId":"%s",
                 "lines":[{"tradeLineId":"%s","locationId":"%s","quantity":1,"equipmentIds":["%s"]}]
                """.formatted(today(), sales, salesLine, site, equipment);
    }

    private void receive(Loan loan, int quantity, String serials) {
        assertThat(fixtures.post(operator, LOAN + "/" + loan.id + "/receive", """
                {"businessDate":"%s","locationId":"%s",
                 "lines":[{"loanLineId":"%s","stockCondition":"AVAILABLE","quantity":%d,"serials":%s}]}
                """.formatted(
                                today(), warehouse, loan.line, quantity, serials)))
                .hasStatus(HttpStatus.CREATED);
    }

    private void tempInstall(Loan loan, UUID site, UUID productId, String equipmentIds) {
        assertThat(fixtures.post(operator, LOAN + "/" + loan.id + "/temp-install", """
                {"businessDate":"%s","projectId":"%s","siteLocationId":"%s",
                 "lines":[{"productId":"%s","fromLocationId":"%s","quantity":1,"equipmentIds":%s}]}
                """.formatted(
                                today(), project(), site, productId, warehouse, equipmentIds)))
                .hasStatus(HttpStatus.CREATED);
    }

    private String sameMethod(Loan loan) {
        return read(fixtures.get(corrector, LOAN + "/{id}", loan.id), "$.data.settlementMethod");
    }

    private String lastChange(Loan loan) {
        return jdbc.sql("""
                        SELECT old_value || '→' || new_value || ':' || reason FROM loan.loan_document_changes
                        WHERE loan_id = :id AND field_name = 'settlementMethod' ORDER BY id DESC LIMIT 1
                        """).param("id", loan.id).query(String.class).single();
    }

    private UUID project() {
        return jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, created_by)
                        VALUES (:code, '정산 방식 시험', uuidv7()) RETURNING id
                        """).param("code", newCode("M-")).query(UUID.class).single();
    }

    private UUID salesDocument() {
        return jdbc.sql("""
                        INSERT INTO project.trade_documents
                            (project_id, trade_type, partner_id, document_no, document_date, status, created_by)
                        VALUES (:project, 'SALES', :partner, :no, CURRENT_DATE, 'CONFIRMED', uuidv7()) RETURNING id
                        """)
                .param("project", project())
                .param("partner", fixtures.partner())
                .param("no", newCode("SO-"))
                .query(UUID.class)
                .single();
    }

    private UUID tradeLine(UUID document, UUID productId, int quantity) {
        return tradeLine(document, productId, quantity, "WAREHOUSE");
    }

    private UUID tradeLine(UUID document, UUID productId, int quantity, String route) {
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

    private int fulfilled(UUID tradeLine) {
        return jdbc.sql("SELECT fulfilled_quantity FROM project.trade_lines WHERE id = :id")
                .param("id", tradeLine)
                .query(Integer.class)
                .single();
    }

    private UUID siteDelivery(UUID sales) {
        return jdbc.sql("""
                        SELECT transaction_id FROM delivery.deliveries
                        WHERE sales_document_id = :s AND status = 'POSTED' AND route = 'WAREHOUSE'
                        """).param("s", sales).query(UUID.class).single();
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
                .query(String.class)
                .single();
    }
}
