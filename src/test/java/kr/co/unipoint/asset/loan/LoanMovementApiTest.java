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

/**
 * 대차 이동: 차입 받기·대여 출고·임시 설치, 차입 직납, ③ 원물 반환분 영구 출고 막기, 대차에 연결한 초기 재고, 차입 상환 배정 (API 목록 "차입 받기", "대여
 * 출고", "빌려 온 장비 임시 설치", INV-39·40·41·60, #89).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LoanMovementApiTest {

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
        approverId = logins.idOf(logins.loginWithPermissions("APPROVE"));
        partner = fixtures.partner();
        product = fixtures.product(false);
        serial = fixtures.product(true);
        warehouse = fixtures.internalLocation();
        fixtures.cutover();
    }

    @Test
    void 권한이_없으면_받거나_내보내거나_임시_설치할_수_없다() {
        Loan loan = borrow("IN_KIND", product, 3);

        assertThat(fixtures.post(
                        viewer, LOAN + "/" + loan.id + "/receive", receiveBody(warehouse, null, loan.line, 1, null)))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.post(
                        viewer, LOAN + "/" + loan.id + "/issue", issueBody(warehouse, loan.line, warehouse, 1, null)))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.post(
                        viewer,
                        LOAN + "/" + loan.id + "/temp-install",
                        tempInstallBody(project(), site(), product, warehouse, 1, null)))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void 차입_받기는_빌려준_업체_소유로_들어오고_받은_수량이_오르며_남은_수량을_넘으면_막는다() {
        Loan loan = borrow("IN_KIND", product, 3);

        MvcTestResult received = receive(loan, warehouse, null, 2, null);

        assertThat(received).hasStatus(HttpStatus.CREATED);
        assertThat(received).bodyJson().extractingPath("$.data.transactionType").isEqualTo("LOAN_IN_RECEIPT");
        assertThat(received).bodyJson().extractingPath("$.data.source.type").isEqualTo("LOAN_DOCUMENT");
        assertThat(received).bodyJson().extractingPath("$.data.source.id").isEqualTo(loan.id.toString());
        assertThat(thirdParty(product, warehouse)).isEqualTo(2);
        assertThat(moved(loan.line)).isEqualTo(2);
        assertThat(fixtures.get(operator, LOAN + "/{id}", loan.id))
                .bodyJson()
                .extractingPath("$.data.lines[0].movedQuantity")
                .isEqualTo(2);

        MvcTestResult over = receive(loan, warehouse, null, 2, null);
        assertThat(over).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(over).bodyJson().extractingPath("$.code").isEqualTo("LOAN_EXCEEDS_REMAINING");
        assertThat(over)
                .bodyJson()
                .extractingPath("$.data.details.remainingQuantity")
                .isEqualTo(1);
    }

    @Test
    void INV39_대여_문서는_받을_수_없고_차입_문서는_내보낼_수_없다() {
        Loan lend = lend(product, 2);
        Loan borrow = borrow("IN_KIND", product, 2);

        MvcTestResult receive = receive(lend, warehouse, null, 1, null);
        assertThat(receive).bodyJson().extractingPath("$.code").isEqualTo("LOAN_STATE_INVALID");
        MvcTestResult issue = fixtures.post(
                operator,
                LOAN + "/" + borrow.id + "/issue",
                issueBody(loanOut(partner), borrow.line, warehouse, 1, null));
        assertThat(issue).bodyJson().extractingPath("$.code").isEqualTo("LOAN_STATE_INVALID");
    }

    @Test
    void 받기를_취소하면_받은_수량이_내려가고_정산한_만큼은_취소할_수_없다() {
        Loan loan = borrow("IN_KIND", product, 3);
        String transaction = read(receive(loan, warehouse, null, 2, null), "$.data.id");

        fixtures.set("loan.loan_lines", loan.line, "settled_quantity = 2");
        MvcTestResult blocked = reverse(transaction);
        assertThat(blocked).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(blocked).bodyJson().extractingPath("$.code").isEqualTo("REVERSAL_NOT_ALLOWED");
        assertThat(blocked).bodyJson().extractingPath("$.data.details.reason").isEqualTo("LOAN_SETTLED");

        fixtures.set("loan.loan_lines", loan.line, "settled_quantity = 0");
        assertThat(reverse(transaction)).hasStatus(HttpStatus.CREATED);
        assertThat(moved(loan.line)).isZero();
        assertThat(thirdParty(product, warehouse)).isZero();
    }

    @Test
    void INV40_고객사_현장으로_받는_것은_원물_반환_방식만이고_장비가_임시_설치된다() {
        UUID site = site();
        UUID project = project();
        Loan inKind = borrow("IN_KIND", serial, 1);
        MvcTestResult blocked = receive(inKind, site, project, 1, "[{\"serialNo\":\"%s\"}]".formatted(newCode("K")));
        assertThat(blocked).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(blocked).bodyJson().extractingPath("$.code").isEqualTo("LOAN_NO_PERMANENT_DELIVERY");

        Loan original = borrow("RETURN_ORIGINAL", serial, 1);
        String serialNo = newCode("R");
        MvcTestResult noProject = receive(original, site, null, 1, "[{\"serialNo\":\"%s\"}]".formatted(serialNo));
        assertThat(noProject)
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("projectId");

        assertThat(receive(original, site, project, 1, "[{\"serialNo\":\"%s\"}]".formatted(serialNo)))
                .hasStatus(HttpStatus.CREATED);
        UUID equipment = equipmentOf(serialNo);
        assertThat(column(equipment, "status")).isEqualTo("TEMP_INSTALLED");
        assertThat(column(equipment, "project_id")).isEqualTo(project.toString());
        assertThat(column(equipment, "owner_partner_id")).isEqualTo(partner.toString());
        assertThat(moved(original.line)).isEqualTo(1);
    }

    @Test
    void INV41_대여_출고는_승인된_문서만_빌려_가는_업체의_대여처로_내보내고_장비는_대여_중이_된다() {
        String serialNo = newCode("O");
        fixtures.open(adjuster, serial, warehouse, 1, "[{\"serialNo\":\"%s\"}]".formatted(serialNo));
        UUID equipment = equipmentOf(serialNo);
        Loan loan = lend(serial, 1);
        UUID loanOut = loanOut(partner);
        String body = issueBody(loanOut, loan.line, warehouse, 1, "[\"%s\"]".formatted(equipment));

        MvcTestResult pending = fixtures.post(operator, LOAN + "/" + loan.id + "/issue", body);
        assertThat(pending).bodyJson().extractingPath("$.code").isEqualTo("LOAN_STATE_INVALID");

        fixtures.set("loan.loan_documents", loan.id, "approval_status = 'APPROVED'");
        MvcTestResult otherPartner = fixtures.post(
                operator,
                LOAN + "/" + loan.id + "/issue",
                issueBody(loanOut(fixtures.partner()), loan.line, warehouse, 1, "[\"%s\"]".formatted(equipment)));
        assertThat(otherPartner)
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("toLocationId");

        MvcTestResult issued = fixtures.post(operator, LOAN + "/" + loan.id + "/issue", body);
        assertThat(issued).hasStatus(HttpStatus.CREATED);
        assertThat(issued).bodyJson().extractingPath("$.data.transactionType").isEqualTo("LOAN_OUT_ISSUE");
        assertThat(column(equipment, "status")).isEqualTo("LOANED_OUT");
        assertThat(column(equipment, "current_location_id")).isEqualTo(loanOut.toString());
        assertThat(column(equipment, "owner_type")).isEqualTo("OWN");
        assertThat(fixtures.balance(serial, loanOut, "AVAILABLE")).isEqualTo(1);
        assertThat(moved(loan.line)).isEqualTo(1);
    }

    @Test
    void INV40_임시_설치는_원물_반환_차입으로_받은_장비만_현장으로_옮기고_받은_수량은_그대로다() {
        Loan loan = borrow("RETURN_ORIGINAL", serial, 2);
        String a = newCode("T");
        String b = newCode("T");
        receive(loan, warehouse, null, 2, "[{\"serialNo\":\"%s\"},{\"serialNo\":\"%s\"}]".formatted(a, b));
        UUID equipment = equipmentOf(a);
        UUID site = site();
        UUID project = project();

        String own = newCode("N");
        fixtures.open(adjuster, serial, warehouse, 1, "[{\"serialNo\":\"%s\"}]".formatted(own));
        MvcTestResult notThisLoan = fixtures.post(
                operator,
                LOAN + "/" + loan.id + "/temp-install",
                tempInstallBody(project, site, serial, warehouse, 1, "[\"%s\"]".formatted(equipmentOf(own))));
        assertThat(notThisLoan)
                .bodyJson()
                .extractingPath("$.data.errors[0].code")
                .isEqualTo("LOAN_MISMATCH");

        MvcTestResult installed = fixtures.post(
                operator,
                LOAN + "/" + loan.id + "/temp-install",
                tempInstallBody(project, site, serial, warehouse, 1, "[\"%s\"]".formatted(equipment)));
        assertThat(installed).hasStatus(HttpStatus.CREATED);
        assertThat(installed)
                .bodyJson()
                .extractingPath("$.data.transactionType")
                .isEqualTo("TEMP_INSTALL");
        assertThat(column(equipment, "status")).isEqualTo("TEMP_INSTALLED");
        assertThat(column(equipment, "project_id")).isEqualTo(project.toString());
        assertThat(moved(loan.line)).isEqualTo(2);

        Loan inKind = borrow("IN_KIND", product, 1);
        MvcTestResult wrongMethod = fixtures.post(
                operator,
                LOAN + "/" + inKind.id + "/temp-install",
                tempInstallBody(project, site, product, warehouse, 1, null));
        assertThat(wrongMethod).bodyJson().extractingPath("$.code").isEqualTo("LOAN_STATE_INVALID");
    }

    @Test
    void INV40_원물_반환_차입분은_창고_출고로_고객에게_내보낼_수_없다() {
        Loan loan = borrow("RETURN_ORIGINAL", serial, 1);
        String serialNo = newCode("B");
        receive(loan, warehouse, null, 1, "[{\"serialNo\":\"%s\"}]".formatted(serialNo));
        UUID sales = salesDocument();
        UUID salesLine = tradeLine(sales, serial, 1, "WAREHOUSE");

        MvcTestResult serialIssue =
                issueToCustomer(sales, salesLine, ",\"equipmentIds\":[\"%s\"]".formatted(equipmentOf(serialNo)), 1);
        assertThat(serialIssue).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(serialIssue).bodyJson().extractingPath("$.code").isEqualTo("LOAN_NO_PERMANENT_DELIVERY");

        // 수량 제품: 같은 업체 소유 재고가 ③ 차입의 받은 수량(2)보다 적어지면 막는다
        Loan original = borrow("RETURN_ORIGINAL", product, 2);
        receive(original, warehouse, null, 2, null);
        Loan inKind = borrow("IN_KIND", product, 1);
        receive(inKind, warehouse, null, 1, null);
        UUID quantitySales = salesDocument();
        UUID quantityLine = tradeLine(quantitySales, product, 2, "WAREHOUSE");

        assertThat(issueToCustomer(quantitySales, quantityLine, "", 1)).hasStatus(HttpStatus.CREATED);
        MvcTestResult covered = issueToCustomer(quantitySales, quantityLine, "", 1);
        assertThat(covered).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(covered).bodyJson().extractingPath("$.code").isEqualTo("LOAN_NO_PERMANENT_DELIVERY");
        assertThat(covered)
                .bodyJson()
                .extractingPath("$.data.details.returnOriginalQuantity")
                .isEqualTo(2);
    }

    @Test
    void INV60_대차가_걸린_초기_재고는_기준일_전_대차의_품목에_연결해_넣고_받은_수량이_오른다() {
        Loan borrow = preCutover("IN", product, 3);
        String body = openingBody(product, warehouse, "THIRD_PARTY", partner, 2, borrow.line);

        MvcTestResult opened = fixtures.post(adjuster, "/api/v1/inventory/opening", body);
        assertThat(opened).hasStatus(HttpStatus.CREATED);
        assertThat(opened).bodyJson().extractingPath("$.data.source.type").isEqualTo("LOAN_DOCUMENT");
        assertThat(moved(borrow.line)).isEqualTo(2);
        assertThat(thirdParty(product, warehouse)).isEqualTo(2);

        MvcTestResult otherOwner = fixtures.post(
                adjuster,
                "/api/v1/inventory/opening",
                openingBody(product, warehouse, "THIRD_PARTY", fixtures.partner(), 1, borrow.line));
        assertThat(otherOwner)
                .bodyJson()
                .extractingPath("$.data.errors[0].code")
                .isEqualTo("LOAN_MISMATCH");
        MvcTestResult over = fixtures.post(
                adjuster,
                "/api/v1/inventory/opening",
                openingBody(product, warehouse, "THIRD_PARTY", partner, 2, borrow.line));
        assertThat(over).bodyJson().extractingPath("$.code").isEqualTo("LOAN_EXCEEDS_REMAINING");

        Loan notPreCutover = borrow("IN_KIND", product, 1);
        MvcTestResult state = fixtures.post(
                adjuster,
                "/api/v1/inventory/opening",
                openingBody(product, warehouse, "THIRD_PARTY", partner, 1, notPreCutover.line));
        assertThat(state).bodyJson().extractingPath("$.code").isEqualTo("LOAN_STATE_INVALID");

        Loan lend = preCutover("OUT", product, 2);
        UUID loanOut = loanOut(partner);
        assertThat(fixtures.post(
                        adjuster,
                        "/api/v1/inventory/opening",
                        openingBody(product, loanOut, "OWN", null, 2, lend.line)))
                .hasStatus(HttpStatus.CREATED);
        assertThat(fixtures.balance(product, loanOut, "AVAILABLE")).isEqualTo(2);
        assertThat(moved(lend.line)).isEqualTo(2);
    }

    @Test
    void INV40_차입_직납은_대차_품목의_받은_수량을_올리고_장비는_빌려준_업체_소유이며_취소하면_되돌린다() {
        Loan loan = borrow("IN_KIND", serial, 2);
        UUID sales = salesDocument();
        UUID salesLine = tradeLine(sales, serial, 2, "DIRECT");
        String serialNo = newCode("D");

        MvcTestResult both = fixtures.post(operator, "/api/v1/delivery/direct", """
                {"salesDocumentId":"%s","deliveryDate":"%s","lines":[{"salesLineId":"%s","purchaseLineId":"%s",
                 "loanLineId":"%s","quantity":1,"serials":[{"serialNo":"%s"}]}]}
                """.formatted(
                        sales, today(), salesLine, UUID.randomUUID(), loan.line, serialNo));
        assertThat(both).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("ONE_SOURCE");

        MvcTestResult delivered = direct(sales, salesLine, loan.line, serialNo);
        assertThat(delivered).hasStatus(HttpStatus.CREATED);
        assertThat(delivered)
                .bodyJson()
                .extractingPath("$.data.lines[0].loanLineId")
                .isEqualTo(loan.line.toString());
        UUID equipment = equipmentOf(serialNo);
        assertThat(column(equipment, "status")).isEqualTo("DELIVERED");
        assertThat(column(equipment, "owner_type")).isEqualTo("THIRD_PARTY");
        assertThat(column(equipment, "owner_partner_id")).isEqualTo(partner.toString());
        assertThat(moved(loan.line)).isEqualTo(1);

        String id = read(delivered, "$.data.id");
        int version = read(delivered, "$.data.version");
        assertThat(fixtures.post(operator, "/api/v1/delivery/" + id + "/cancel", """
                        {"reason":"현장 착오","version":%d}""".formatted(version)))
                .hasStatus(HttpStatus.OK);
        assertThat(moved(loan.line)).isZero();

        Loan original = borrow("RETURN_ORIGINAL", serial, 1);
        MvcTestResult blocked = direct(sales, salesLine, original.line, newCode("D"));
        assertThat(blocked).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(blocked).bodyJson().extractingPath("$.code").isEqualTo("LOAN_NO_PERMANENT_DELIVERY");
    }

    @Test
    void 차입_상환_배정은_같은_장비로_갚는_진행_중인_차입에만_자사_재고로_한다() {
        fixtures.open(adjuster, product, warehouse, 2, null);
        Loan inKind = borrow("IN_KIND", product, 1);
        String loanNo = read(fixtures.get(operator, LOAN + "/{id}", inKind.id), "$.data.loanNo");

        MvcTestResult allocated = fixtures.post(operator, "/api/v1/allocation", """
                {"loanDocumentId":"%s","productId":"%s","ownerType":"OWN","quantity":1}
                """.formatted(inKind.id, product));
        assertThat(allocated).hasStatus(HttpStatus.CREATED);
        assertThat(allocated).bodyJson().extractingPath("$.data.target.type").isEqualTo("LOAN_REPAY");
        assertThat(allocated)
                .bodyJson()
                .extractingPath("$.data.target.loanDocument.loanNo")
                .isEqualTo(loanNo);
        assertThat(fixtures.get(operator, "/api/v1/allocation?loanDocumentId={id}", inKind.id))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(1);

        Loan original = borrow("RETURN_ORIGINAL", product, 1);
        MvcTestResult wrongMethod = fixtures.post(operator, "/api/v1/allocation", """
                {"loanDocumentId":"%s","productId":"%s","ownerType":"OWN","quantity":1}
                """.formatted(original.id, product));
        assertThat(wrongMethod).bodyJson().extractingPath("$.code").isEqualTo("LOAN_STATE_INVALID");
        MvcTestResult both =
                fixtures.post(operator, "/api/v1/allocation", """
                {"projectId":"%s","loanDocumentId":"%s","productId":"%s","ownerType":"OWN","quantity":1}
                """.formatted(project(), inKind.id, product));
        assertThat(both).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("ONE_TARGET");
    }

    private record Loan(UUID id, UUID line) {}

    private Loan borrow(String method, UUID productId, int quantity) {
        return create(operator, """
                {"direction":"IN","partnerId":"%s","settlementMethod":"%s","lines":[{"productId":"%s","quantity":%d}]}
                """.formatted(partner, method, productId, quantity));
    }

    private Loan lend(UUID productId, int quantity) {
        return create(operator, """
                {"direction":"OUT","partnerId":"%s","settlementMethod":"RETURN_ORIGINAL","reviewerId":"%s",
                 "lines":[{"productId":"%s","quantity":%d}]}
                """.formatted(partner, approverId, productId, quantity));
    }

    private Loan preCutover(String direction, UUID productId, int quantity) {
        return create(adjuster, """
                {"direction":"%s","partnerId":"%s","settlementMethod":"IN_KIND","preCutover":true,
                 "lines":[{"productId":"%s","quantity":%d}]}
                """.formatted(direction, partner, productId, quantity));
    }

    private Loan create(Cookie session, String body) {
        MvcTestResult result = fixtures.post(session, LOAN, body);
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return new Loan(
                UUID.fromString(read(result, "$.data.id")), UUID.fromString(read(result, "$.data.lines[0].id")));
    }

    private MvcTestResult receive(Loan loan, UUID location, UUID project, int quantity, String serials) {
        return fixtures.post(
                operator,
                LOAN + "/" + loan.id + "/receive",
                receiveBody(location, project, loan.line, quantity, serials));
    }

    private static String receiveBody(UUID location, UUID project, UUID line, int quantity, String serials) {
        return """
                {"businessDate":"%s","locationId":"%s","projectId":%s,
                 "lines":[{"loanLineId":"%s","stockCondition":"AVAILABLE","quantity":%d,"serials":%s}]}
                """.formatted(today(), location, quote(project), line, quantity, serials);
    }

    private static String issueBody(UUID to, UUID line, UUID from, int quantity, String equipmentIds) {
        return """
                {"businessDate":"%s","toLocationId":"%s",
                 "lines":[{"loanLineId":"%s","fromLocationId":"%s","quantity":%d,"equipmentIds":%s}]}
                """.formatted(today(), to, line, from, quantity, equipmentIds);
    }

    private static String tempInstallBody(
            UUID project, UUID site, UUID productId, UUID from, int quantity, String equipmentIds) {
        return """
                {"businessDate":"%s","projectId":"%s","siteLocationId":"%s",
                 "lines":[{"productId":"%s","fromLocationId":"%s","quantity":%d,"equipmentIds":%s}]}
                """.formatted(today(), project, site, productId, from, quantity, equipmentIds);
    }

    private String openingBody(
            UUID productId, UUID location, String ownerType, UUID owner, int quantity, UUID loanLine) {
        return """
                {"businessDate":"%s","lines":[{"productId":"%s","locationId":"%s","stockCondition":"AVAILABLE",
                 "ownerType":"%s","ownerPartnerId":%s,"quantity":%d,"loanLineId":"%s"}]}
                """.formatted(fixtures.cutover(), productId, location, ownerType, quote(owner), quantity, loanLine);
    }

    private MvcTestResult direct(UUID sales, UUID salesLine, UUID loanLine, String serialNo) {
        return fixtures.post(
                operator, "/api/v1/delivery/direct", """
                {"salesDocumentId":"%s","deliveryDate":"%s","lines":[{"salesLineId":"%s","loanLineId":"%s",
                 "quantity":1,"serials":[{"serialNo":"%s"}]}]}
                """.formatted(sales, today(), salesLine, loanLine, serialNo));
    }

    private MvcTestResult issueToCustomer(UUID sales, UUID salesLine, String extra, int quantity) {
        return fixtures.post(operator, "/api/v1/delivery/issue", """
                {"businessDate":"%s","tradeDocumentId":"%s","lines":[{"tradeLineId":"%s","locationId":"%s",
                 "ownerType":"THIRD_PARTY","ownerPartnerId":"%s","quantity":%d%s}]}
                """.formatted(
                        today(), sales, salesLine, warehouse, partner, quantity, extra));
    }

    private MvcTestResult reverse(String transaction) {
        return fixtures.post(
                operator,
                "/api/v1/inventory/stock-transaction/%s/reversal".formatted(transaction),
                "{\"reason\":\"잘못 받음\"}");
    }

    private UUID site() {
        return fixtures.externalLocation("CUSTOMER_SITE");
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

    private UUID project() {
        return jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, created_by)
                        VALUES (:code, '대차 이동 시험', uuidv7()) RETURNING id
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

    private int moved(UUID line) {
        return jdbc.sql("SELECT moved_quantity FROM loan.loan_lines WHERE id = :id")
                .param("id", line)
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
                .query(String.class)
                .single();
    }

    private static String quote(UUID value) {
        return value == null ? "null" : "\"" + value + "\"";
    }
}
