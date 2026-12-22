package kr.co.unipoint.asset.cost;

import static kr.co.unipoint.asset.support.StockFixtures.newCode;
import static kr.co.unipoint.asset.support.StockFixtures.read;
import static kr.co.unipoint.asset.support.StockFixtures.today;
import static kr.co.unipoint.asset.support.TestLogins.xsrf;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** 프로젝트 금액·마진 (API 목록 "프로젝트 금액·마진", 재고 원장 처리 규칙 14절, #79·#80). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ProjectMarginApiTest {

    private static final String MARGIN = "/api/v1/cost/project/{id}/margin";

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    StockFixtures fixtures;
    TestLogins logins;
    Cookie manager;
    UUID location;
    UUID product;
    UUID project;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        manager = logins.loginWithPermissions(
                "STOCK_OPERATE", "STOCK_ADJUST", "DOCUMENT_MANAGE", "COST_VIEW", "COST_EDIT");
        fixtures.cutover();
        location = fixtures.internalLocation();
        product = fixtures.product(false);
        project = project();
    }

    @Test
    void COST_VIEW가_없으면_403_없는_프로젝트는_404() {
        assertThat(fixtures.get(logins.loginWithPermissions("STOCK_OPERATE", "AUDIT_VIEW"), MARGIN, project))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.get(logins.loginWithPermissions("COST_VIEW"), MARGIN, project))
                .hasStatus(HttpStatus.OK);
        assertThat(fixtures.get(manager, MARGIN, UUID.randomUUID())).hasStatus(HttpStatus.NOT_FOUND);
    }

    /** 규칙 14절 예시: 3대를 1,000에 팔고 2대는 700에 이 프로젝트용으로 발주, 1대는 보유 재고(이동평균 650)에서 배정, 운송비 30. */
    @Test
    void 예정은_문서와_배정으로_실제는_나간_물건의_원가로_계산한다() {
        openWithCost(1, "650");
        UUID sales = document("SALES");
        UUID salesLine = line(sales, product, 3, "WAREHOUSE");
        price(sales, salesLine, "1000");
        UUID purchase = document("PURCHASE");
        UUID purchaseLine = line(purchase, product, 2, "WAREHOUSE");
        price(purchase, purchaseLine, "700");
        allocate(1);
        extraCost("30");

        MvcTestResult planned = margin();
        assertThat(planned).hasStatus(HttpStatus.OK);
        assertThat(planned).bodyJson().extractingPath("$.data.planned.salesKrw").isEqualTo("3000.00");
        assertThat(planned).bodyJson().extractingPath("$.data.planned.costKrw").isEqualTo("2080.00");
        assertThat(planned)
                .bodyJson()
                .extractingPath("$.data.planned.extraCostKrw")
                .isEqualTo("30.00");
        assertThat(planned)
                .bodyJson()
                .extractingPath("$.data.planned.marginKrw")
                .isEqualTo("920.00");
        assertThat(planned)
                .bodyJson()
                .extractingPath("$.data.planned.marginRate")
                .isEqualTo("30.7");
        assertThat(planned).bodyJson().extractingPath("$.data.actual.salesKrw").isEqualTo("0.00");
        assertThat(planned)
                .bodyJson()
                .extractingPath("$.data.actual.marginRate")
                .isNull();
        assertThat(planned)
                .bodyJson()
                .extractingPath("$.data.products[0].allocatedStock.amountKrw")
                .isEqualTo("650.00");
        assertThat(planned)
                .bodyJson()
                .extractingPath("$.data.products[0].purchase.lines[0].amountKrw")
                .isEqualTo("1400.00");

        // 발주 2대가 들어오면 평균은 (650 + 1,400) ÷ 3. 2대를 내보내면 그때 평균으로 나간다
        receive(purchase, purchaseLine, 2);
        issue(sales, salesLine, 2);
        MvcTestResult delivered = margin();
        assertThat(delivered)
                .bodyJson()
                .extractingPath("$.data.actual.salesKrw")
                .isEqualTo("2000.00");
        assertThat(delivered).bodyJson().extractingPath("$.data.actual.costKrw").isEqualTo("1397.00");
        assertThat(delivered)
                .bodyJson()
                .extractingPath("$.data.actual.marginKrw")
                .isEqualTo("603.00");
        assertThat(delivered)
                .bodyJson()
                .extractingPath("$.data.actual.marginRate")
                .isEqualTo("30.2");
        assertThat(delivered)
                .bodyJson()
                .extractingPath("$.data.products[0].actualCost.bases[0]")
                .isEqualTo("MOVING_AVERAGE");
        assertThat(delivered)
                .bodyJson()
                .extractingPath("$.data.products[0].actualMarginKrw")
                .isEqualTo("633.00");

        // 1대 반품: 매출·원가에서 빠진다(같은 평균으로 돌아온다)
        customerReturn(salesLine, 1);
        MvcTestResult returned = margin();
        assertThat(returned).bodyJson().extractingPath("$.data.actual.salesKrw").isEqualTo("1000.00");
        assertThat(returned).bodyJson().extractingPath("$.data.actual.costKrw").isEqualTo("713.00");
        assertThat(returned)
                .bodyJson()
                .extractingPath("$.data.products[0].actualCost.quantity")
                .isEqualTo(1);
        assertThat(returned)
                .bodyJson()
                .extractingPath("$.data.warnings")
                .asArray()
                .isEmpty();
    }

    @Test
    void 직납은_직납_발주_단가로_원가를_모르면_경고한다() {
        UUID sales = document("SALES");
        UUID directSales = line(sales, product, 1, "DIRECT");
        price(sales, directSales, "1000");
        UUID purchase = document("PURCHASE");
        UUID directPurchase = line(purchase, product, 1, "DIRECT");
        price(purchase, directPurchase, "800");
        UUID serial = fixtures.product(true);
        UUID serialLine = line(sales, serial, 1, "WAREHOUSE");
        assertThat(fixtures.post(
                        manager, "/api/v1/delivery/direct", """
                        {"salesDocumentId":"%s","deliveryDate":"%s","lines":[
                         {"salesLineId":"%s","purchaseLineId":"%s","quantity":1}]}
                        """.formatted(sales, today(), directSales, directPurchase)))
                .hasStatus(HttpStatus.CREATED);

        // 단가 없는 시리얼 장비(초기 재고)를 창고에서 내보낸다
        String entry = read(
                fixtures.open(manager, serial, location, 1, "[{\"serialNo\":\"%s\"}]".formatted(newCode("SN"))),
                "$.data.lines[0].id");
        UUID equipment = jdbc.sql("SELECT equipment_id FROM inventory.ledger_entries WHERE id = :id")
                .param("id", UUID.fromString(entry))
                .query(UUID.class)
                .single();
        assertThat(fixtures.post(manager, "/api/v1/delivery/issue", """
                        {"businessDate":"%s","tradeDocumentId":"%s","lines":[
                         {"tradeLineId":"%s","locationId":"%s","quantity":1,"equipmentIds":["%s"]}]}
                        """.formatted(
                                today(), sales, serialLine, location, equipment)))
                .hasStatus(HttpStatus.CREATED);

        MvcTestResult result = margin();

        assertThat(result).bodyJson().extractingPath("$.data.actual.salesKrw").isEqualTo("1000.00");
        assertThat(result).bodyJson().extractingPath("$.data.actual.costKrw").isEqualTo("800.00");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.actual.unknownCostQuantity")
                .isEqualTo(1);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.products[?(@.product.id == '%s')].actualCost.bases[0]".formatted(product))
                .asArray()
                .containsExactly("DIRECT");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.warnings[?(@.type == 'COST_UNKNOWN')].product.id")
                .asArray()
                .containsExactly(serial.toString());
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.warnings[?(@.type == 'PRICE_MISSING')].product.id")
                .asArray()
                .containsExactly(serial.toString());
    }

    @Test
    void 시리얼은_그_장비의_원가로_교체하면_교체_장비의_원가로_본다() {
        UUID serial = fixtures.product(true);
        MvcTestResult opened = fixtures.open(
                manager,
                serial,
                location,
                2,
                "[{\"serialNo\":\"%s\"},{\"serialNo\":\"%s\"}]".formatted(newCode("SN"), newCode("SN")));
        UUID first = equipmentOf(read(opened, "$.data.lines[0].id"), "500");
        UUID second = equipmentOf(read(opened, "$.data.lines[1].id"), "600");
        UUID sales = document("SALES");
        UUID salesLine = line(sales, serial, 1, "WAREHOUSE");
        price(sales, salesLine, "1000");
        assertThat(fixtures.post(
                        manager, "/api/v1/delivery/issue", """
                        {"businessDate":"%s","tradeDocumentId":"%s","lines":[
                         {"tradeLineId":"%s","locationId":"%s","quantity":1,"equipmentIds":["%s"]}]}
                        """.formatted(today(), sales, salesLine, location, first)))
                .hasStatus(HttpStatus.CREATED);
        assertThat(margin()).bodyJson().extractingPath("$.data.actual.costKrw").isEqualTo("500.00");

        assertThat(fixtures.post(manager, "/api/v1/delivery/exchange", """
                        {"businessDate":"%s","reason":"초기 불량","items":[
                         {"returnedEquipmentId":"%s","receiveLocationId":"%s","replacementEquipmentId":"%s"}]}
                        """.formatted(today(), first, location, second)))
                .hasStatus(HttpStatus.CREATED);

        MvcTestResult result = margin();
        assertThat(result).bodyJson().extractingPath("$.data.actual.salesKrw").isEqualTo("1000.00");
        assertThat(result).bodyJson().extractingPath("$.data.actual.costKrw").isEqualTo("600.00");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.products[0].actualCost.bases[0]")
                .isEqualTo("OPENING");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.products[0].actualCost.quantity")
                .isEqualTo(1);
    }

    @Test
    void 차입_직납은_정산_전에는_원가를_모르고_매입으로_전환하면_전환_단가가_원가다() {
        UUID lender = fixtures.partner();
        Loan loan = borrow(lender, "CONVERT", product, 2);
        loanDirect(loan, product, 2);

        MvcTestResult before = margin();
        assertThat(before).bodyJson().extractingPath("$.data.actual.costKrw").isEqualTo("0.00");
        assertThat(before)
                .bodyJson()
                .extractingPath("$.data.actual.unknownCostQuantity")
                .isEqualTo(2);

        UUID purchase = purchaseElsewhere(lender);
        UUID purchaseLine = line(purchase, product, 2, "WAREHOUSE");
        settle(loan, purchase, 2, null, null, purchaseLine);
        // 전환 단가를 아직 넣지 않았으면 모름
        assertThat(margin())
                .bodyJson()
                .extractingPath("$.data.actual.unknownCostQuantity")
                .isEqualTo(2);

        price(purchase, purchaseLine, "700");
        assertActualCost("1400.00", "LOAN_CONVERT");
    }

    @Test
    void 차입_직납을_수량_품목으로_상환하면_상환할_때_이동평균이_원가다() {
        openWithCost(1, "100");
        openWithCost(1, "200");
        Loan loan = borrow(fixtures.partner(), "IN_KIND", product, 1);
        loanDirect(loan, product, 1);
        settle(loan, null, 1, location, null, null);
        // 상환 뒤에 들어온 재고는 원가를 바꾸지 않는다
        UUID later = document("PURCHASE");
        fixtures.set("project.trade_documents", later, "project_id = '%s'".formatted(project()));
        UUID laterLine = line(later, product, 1, "WAREHOUSE");
        price(later, laterLine, "900");
        receive(later, laterLine, 1);

        assertActualCost("150.00", "LOAN_REPAY");
    }

    @Test
    void 같은_제품_두_줄을_한_번에_상환해도_줄마다_원가를_찾는다() {
        openWithCost(2, "100");
        MvcTestResult created =
                fixtures.post(manager, "/api/v1/loan", """
                {"direction":"IN","partnerId":"%s","settlementMethod":"IN_KIND","lines":[
                 {"productId":"%s","quantity":1},{"productId":"%s","quantity":1}]}
                """.formatted(fixtures.partner(), product, product));
        assertThat(created).hasStatus(HttpStatus.CREATED);
        UUID id = UUID.fromString(read(created, "$.data.id"));
        Loan one = new Loan(id, UUID.fromString(read(created, "$.data.lines[0].id")));
        Loan two = new Loan(id, UUID.fromString(read(created, "$.data.lines[1].id")));
        loanDirect(one, product, 1);
        loanDirect(two, product, 1);
        assertThat(fixtures.post(manager, "/api/v1/loan/" + id + "/settle", """
                        {"businessDate":"%s","lines":[
                         {"loanLineId":"%s","quantity":1,"fromLocationId":"%s"},
                         {"loanLineId":"%s","quantity":1,"fromLocationId":"%s"}]}
                        """.formatted(
                                today(), one.line, location, two.line, location)))
                .hasStatus(HttpStatus.CREATED);

        assertActualCost("200.00", "LOAN_REPAY");
    }

    @Test
    void 차입_직납을_시리얼_장비로_상환하면_내준_장비의_원가다() {
        UUID serial = fixtures.product(true);
        MvcTestResult opened = fixtures.open(
                manager,
                serial,
                location,
                2,
                "[{\"serialNo\":\"%s\"},{\"serialNo\":\"%s\"}]".formatted(newCode("SN"), newCode("SN")));
        UUID repaid = equipmentOf(read(opened, "$.data.lines[0].id"), "500");
        equipmentOf(read(opened, "$.data.lines[1].id"), "900");
        Loan loan = borrow(fixtures.partner(), "IN_KIND", serial, 1);
        loanDirect(loan, serial, 1, "[{\"serialNo\":\"%s\"}]".formatted(newCode("SN")));
        settle(loan, null, 1, location, repaid, null);

        assertActualCost("500.00", "LOAN_REPAY");
    }

    // ---- 도움 ----

    private record Loan(UUID id, UUID line) {}

    private Loan borrow(UUID lender, String method, UUID productId, int quantity) {
        MvcTestResult result =
                fixtures.post(manager, "/api/v1/loan", """
                {"direction":"IN","partnerId":"%s","settlementMethod":"%s","lines":[{"productId":"%s","quantity":%d}]}
                """.formatted(lender, method, productId, quantity));
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return new Loan(
                UUID.fromString(read(result, "$.data.id")), UUID.fromString(read(result, "$.data.lines[0].id")));
    }

    /** 빌린 물건을 창고를 거치지 않고 이 프로젝트의 매출 품목으로 바로 납품한다. */
    private void loanDirect(Loan loan, UUID productId, int quantity) {
        loanDirect(loan, productId, quantity, "null");
    }

    private void loanDirect(Loan loan, UUID productId, int quantity, String serials) {
        UUID sales = document("SALES");
        UUID salesLine = line(sales, productId, quantity, "DIRECT");
        price(sales, salesLine, "1000");
        assertThat(fixtures.post(manager, "/api/v1/delivery/direct", """
                        {"salesDocumentId":"%s","deliveryDate":"%s","lines":[
                         {"salesLineId":"%s","loanLineId":"%s","quantity":%d,"serials":%s}]}
                        """.formatted(
                                sales, today(), salesLine, loan.line, quantity, serials)))
                .hasStatus(HttpStatus.CREATED);
    }

    /** 전환 매입 문서. 이 프로젝트의 매입이면 예정 원가에 섞이므로 다른 프로젝트에 만든다. */
    private UUID purchaseElsewhere(UUID partner) {
        UUID document = document("PURCHASE");
        fixtures.set(
                "project.trade_documents",
                document,
                "project_id = '%s', partner_id = '%s'".formatted(project(), partner));
        return document;
    }

    private void settle(Loan loan, UUID tradeDocument, int quantity, UUID from, UUID equipment, UUID tradeLine) {
        assertThat(fixtures.post(manager, "/api/v1/loan/" + loan.id + "/settle", """
                        {"businessDate":"%s","tradeDocumentId":%s,"lines":[
                         {"loanLineId":"%s","quantity":%d,"fromLocationId":%s,"equipmentIds":%s,"tradeLineId":%s}]}
                        """.formatted(
                                today(),
                                quote(tradeDocument),
                                loan.line,
                                quantity,
                                quote(from),
                                equipment == null ? "null" : "[" + quote(equipment) + "]",
                                quote(tradeLine))))
                .hasStatus(HttpStatus.CREATED);
    }

    private static String quote(UUID value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    private void assertActualCost(String cost, String basis) {
        MvcTestResult result = margin();
        assertThat(result).bodyJson().extractingPath("$.data.actual.costKrw").isEqualTo(cost);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.actual.unknownCostQuantity")
                .isEqualTo(0);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.products[0].actualCost.bases")
                .asArray()
                .containsExactly(basis);
    }

    /** 초기 재고 원장 행에 단가를 넣고 그 장비를 준다. */
    private UUID equipmentOf(String ledgerEntryId, String unitCost) {
        assertThat(patch("/api/v1/cost/opening-cost", """
                        {"lines":[{"ledgerEntryId":"%s","unitCost":"%s"}]}
                        """.formatted(ledgerEntryId, unitCost)))
                .hasStatus(HttpStatus.OK);
        return jdbc.sql("SELECT equipment_id FROM inventory.ledger_entries WHERE id = :id")
                .param("id", UUID.fromString(ledgerEntryId))
                .query(UUID.class)
                .single();
    }

    private MvcTestResult margin() {
        return fixtures.get(manager, MARGIN, project);
    }

    private UUID project() {
        return jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, created_by)
                        VALUES (:code, '마진 시험', uuidv7()) RETURNING id
                        """).param("code", newCode("M-")).query(UUID.class).single();
    }

    private UUID document(String tradeType) {
        return jdbc.sql("""
                        INSERT INTO project.trade_documents
                            (project_id, trade_type, partner_id, document_no, document_date, status, created_by)
                        VALUES (:project, :type, :partner, :no, :date, 'CONFIRMED', uuidv7()) RETURNING id
                        """)
                .param("project", project)
                .param("type", tradeType)
                .param("partner", fixtures.partner())
                .param("no", newCode("MD-"))
                .param("date", today())
                .query(UUID.class)
                .single();
    }

    private UUID line(UUID document, UUID productId, int quantity, String route) {
        return jdbc.sql("""
                        INSERT INTO project.trade_lines (document_id, line_no, product_id, quantity, route, created_by)
                        VALUES (:document,
                                (SELECT coalesce(max(line_no), 0) + 1 FROM project.trade_lines WHERE document_id = :document),
                                :product, :quantity, :route, uuidv7()) RETURNING id
                        """)
                .param("document", document)
                .param("product", productId)
                .param("quantity", quantity)
                .param("route", route)
                .query(UUID.class)
                .single();
    }

    private void openWithCost(int quantity, String unitCost) {
        String entry = read(fixtures.open(manager, product, location, quantity, null), "$.data.lines[0].id");
        assertThat(patch("/api/v1/cost/opening-cost", """
                        {"lines":[{"ledgerEntryId":"%s","unitCost":"%s"}]}
                        """.formatted(entry, unitCost)))
                .hasStatus(HttpStatus.OK);
    }

    private void price(UUID document, UUID line, String unitPrice) {
        assertThat(patch("/api/v1/cost/trade-document/%s/line-price".formatted(document), """
                        {"lines":[{"tradeLineId":"%s","unitPrice":"%s"}]}
                        """.formatted(
                                line, unitPrice)))
                .hasStatus(HttpStatus.OK);
    }

    private void allocate(int quantity) {
        assertThat(fixtures.post(manager, "/api/v1/allocation", """
                        {"projectId":"%s","productId":"%s","ownerType":"OWN","quantity":%d}
                        """.formatted(project, product, quantity)))
                .hasStatus(HttpStatus.CREATED);
    }

    private void extraCost(String amount) {
        assertThat(fixtures.post(
                        manager, "/api/v1/cost/extra-cost", UUID.randomUUID(), """
                        {"projectId":"%s","costType":"SHIPPING","amount":"%s","costDate":"%s"}
                        """.formatted(project, amount, today())))
                .hasStatus(HttpStatus.CREATED);
    }

    private void receive(UUID document, UUID line, int quantity) {
        assertThat(fixtures.post(manager, "/api/v1/delivery/receipt", """
                        {"businessDate":"%s","tradeDocumentId":"%s","lines":[
                         {"tradeLineId":"%s","locationId":"%s","stockCondition":"AVAILABLE","quantity":%d}]}
                        """.formatted(
                                today(), document, line, location, quantity)))
                .hasStatus(HttpStatus.CREATED);
    }

    private void issue(UUID document, UUID line, int quantity) {
        assertThat(fixtures.post(
                        manager, "/api/v1/delivery/issue", """
                        {"businessDate":"%s","tradeDocumentId":"%s","lines":[
                         {"tradeLineId":"%s","locationId":"%s","quantity":%d}]}
                        """.formatted(today(), document, line, location, quantity)))
                .hasStatus(HttpStatus.CREATED);
    }

    private void customerReturn(UUID salesLine, int quantity) {
        UUID deliveryLine = jdbc.sql("SELECT id FROM delivery.delivery_lines WHERE sales_line_id = :line")
                .param("line", salesLine)
                .query(UUID.class)
                .single();
        assertThat(fixtures.post(manager, "/api/v1/delivery/customer-return", """
                        {"businessDate":"%s","locationId":"%s","reason":"불량","lines":[
                         {"deliveryLineId":"%s","quantity":%d}]}
                        """.formatted(
                                today(), location, deliveryLine, quantity)))
                .hasStatus(HttpStatus.CREATED);
    }

    private MvcTestResult patch(String uri, String body) {
        return mvc.patch()
                .uri(uri)
                .cookie(manager)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }
}
