package kr.co.unipoint.asset.cost;

import static kr.co.unipoint.asset.support.StockFixtures.newCode;
import static kr.co.unipoint.asset.support.StockFixtures.read;
import static kr.co.unipoint.asset.support.StockFixtures.today;
import static kr.co.unipoint.asset.support.TestLogins.xsrf;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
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

/** 창고 재고 평가액 (API 목록 "창고 재고 평가액", 재고 원장 처리 규칙 14절, #80·#81). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class StockValuationApiTest {

    private static final String VALUATION = "/api/v1/cost/stock-valuation";

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    StockFixtures fixtures;
    TestLogins logins;
    Cookie manager;
    UUID first;
    UUID second;
    UUID product;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        manager = logins.loginWithPermissions(
                "STOCK_OPERATE", "STOCK_ADJUST", "DOCUMENT_MANAGE", "COST_VIEW", "COST_EDIT");
        fixtures.cutover();
        first = fixtures.internalLocation();
        second = fixtures.internalLocation();
        product = fixtures.product(false);
    }

    @Test
    void COST_VIEW가_없으면_403() {
        assertThat(fixtures.get(logins.loginWithPermissions("STOCK_OPERATE", "AUDIT_VIEW"), VALUATION))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.get(logins.loginWithPermissions("COST_VIEW"), VALUATION))
                .hasStatus(HttpStatus.OK);
    }

    @Test
    void 평가액_내보내기는_조회와_같은_조건으로_화면_열을_주고_COST_VIEW가_없으면_403() {
        openWithCost(4, "100");
        String code = jdbc.sql("SELECT item_code FROM product.products WHERE id = :id")
                .param("id", product)
                .query(String.class)
                .single();
        String category = jdbc.sql("""
                        SELECT c.name FROM product.products p JOIN product.product_categories c ON c.id = p.category_id
                        WHERE p.id = :id
                        """).param("id", product).query(String.class).single();

        MvcTestResult result = fixtures.get(manager, VALUATION + "/export?productId={id}", product);
        assertThat(result.getResponse().getHeader("Content-Disposition"))
                .contains(URLEncoder.encode("재고_평가액_" + today() + ".csv", StandardCharsets.UTF_8));
        assertThat(StockFixtures.csvLines(result))
                .containsExactly(
                        "Item Code,제품명,품목군,수량,단위,이동평균 단가(원),평가액(원),단가 모름",
                        "%s,재고 %s,%s,4,EA,100.0000,400.00,0".formatted(code, code, category));

        // 조건은 조회와 같다: 단가 모르는 제품만 보면 없다
        assertThat(StockFixtures.csvLines(
                        fixtures.get(manager, VALUATION + "/export?productId={id}&unknownOnly=true", product)))
                .hasSize(1);
        assertThat(fixtures.get(
                        logins.loginWithPermissions("STOCK_OPERATE"), VALUATION + "/export?productId={id}", product))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void 자사_재고를_이동평균으로_평가하고_단가_모르는_수량은_따로_센다() {
        openWithCost(4, "100");
        UUID purchase = document("PURCHASE");
        UUID purchaseLine = line(purchase, 2);
        price(purchase, purchaseLine, "400");
        receive(purchase, purchaseLine, second, 2);
        String unplanned = unplanned(1);

        MvcTestResult before = valuation("");
        assertThat(before).hasStatus(HttpStatus.OK);
        assertThat(before).bodyJson().extractingPath("$.data.asOfDate").isEqualTo(today().toString());
        assertThat(before).bodyJson().extractingPath("$.data.items[0].quantity").isEqualTo(7);
        assertThat(before)
                .bodyJson()
                .extractingPath("$.data.items[0].movingAverageKrw")
                .isEqualTo("200.0000");
        assertThat(before)
                .bodyJson()
                .extractingPath("$.data.items[0].unknownQuantity")
                .isEqualTo(1);
        assertThat(before)
                .bodyJson()
                .extractingPath("$.data.items[0].amountKrw")
                .isEqualTo("1200.00");
        assertThat(before).bodyJson().extractingPath("$.data.totalKrw").isEqualTo("1200.00");
        assertThat(before).bodyJson().extractingPath("$.data.unknownQuantity").isEqualTo(1);

        // 정상 재고에서 나가므로 검수 대기에 있는 발주 외 입고분(단가 모름)은 남는다
        UUID sales = document("SALES");
        issue(sales, line(sales, 2), 2);
        MvcTestResult issued = valuation("");
        assertThat(issued).bodyJson().extractingPath("$.data.items[0].quantity").isEqualTo(5);
        assertThat(issued)
                .bodyJson()
                .extractingPath("$.data.items[0].unknownQuantity")
                .isEqualTo(1);
        assertThat(issued)
                .bodyJson()
                .extractingPath("$.data.items[0].amountKrw")
                .isEqualTo("800.00");

        // 창고로 좁히면 그 창고 수량만 회사 전체 평균으로 평가한다
        assertThat(valuation("&warehouseId=" + warehouseOf(second)))
                .bodyJson()
                .extractingPath("$.data.items[0].amountKrw")
                .isEqualTo("400.00");

        // 기준일까지의 처리만 본다
        MvcTestResult opening = valuation("&asOfDate=" + fixtures.cutover());
        assertThat(opening)
                .bodyJson()
                .extractingPath("$.data.items[0].quantity")
                .isEqualTo(4);
        assertThat(opening)
                .bodyJson()
                .extractingPath("$.data.items[0].amountKrw")
                .isEqualTo("400.00");

        // 취소한 처리는 없던 것으로 본다
        assertThat(fixtures.post(
                        manager,
                        "/api/v1/inventory/stock-transaction/%s/reversal".formatted(unplanned),
                        "{\"reason\":\"잘못 넣음\"}"))
                .hasStatus(HttpStatus.CREATED);
        MvcTestResult reversed = valuation("");
        assertThat(reversed)
                .bodyJson()
                .extractingPath("$.data.items[0].quantity")
                .isEqualTo(4);
        assertThat(reversed)
                .bodyJson()
                .extractingPath("$.data.items[0].amountKrw")
                .isEqualTo("800.00");
    }

    @Test
    void 단가를_모르는_시리얼_장비는_평가액에_넣지_않는다() {
        UUID serial = fixtures.product(true);
        fixtures.open(manager, serial, first, 1, "[{\"serialNo\":\"%s\"}]".formatted(newCode("SN")));

        MvcTestResult result = fixtures.get(manager, VALUATION + "?productId={id}", serial);

        assertThat(result).bodyJson().extractingPath("$.data.items[0].quantity").isEqualTo(1);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.items[0].unknownQuantity")
                .isEqualTo(1);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.items[0].movingAverageKrw")
                .isNull();
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.items[0].amountKrw")
                .isEqualTo("0.00");
    }

    @Test
    void 매입으로_전환한_차입_재고는_전환_단가로_평가하고_단가가_없으면_모름으로_센다() {
        openWithCost(2, "100");
        UUID lender = fixtures.partner();
        MvcTestResult loan = fixtures.post(manager, "/api/v1/loan", """
                {"direction":"IN","partnerId":"%s","settlementMethod":"CONVERT","lines":[{"productId":"%s","quantity":2}]}
                """.formatted(lender, product));
        assertThat(loan).hasStatus(HttpStatus.CREATED);
        String loanId = read(loan, "$.data.id");
        String loanLine = read(loan, "$.data.lines[0].id");
        assertThat(fixtures.post(
                        manager, "/api/v1/loan/" + loanId + "/receive", """
                        {"businessDate":"%s","locationId":"%s",
                         "lines":[{"loanLineId":"%s","stockCondition":"AVAILABLE","quantity":2}]}
                        """.formatted(today(), first, loanLine)))
                .hasStatus(HttpStatus.CREATED);
        // 빌린 재고는 우리 것이 아니라 세지 않는다
        assertThat(valuation(""))
                .bodyJson()
                .extractingPath("$.data.items[0].quantity")
                .isEqualTo(2);

        UUID purchase = document("PURCHASE");
        fixtures.set("project.trade_documents", purchase, "partner_id = '%s'".formatted(lender));
        UUID purchaseLine = line(purchase, 2);
        assertThat(fixtures.post(manager, "/api/v1/loan/" + loanId + "/settle", """
                        {"businessDate":"%s","tradeDocumentId":"%s","lines":[
                         {"loanLineId":"%s","quantity":2,"fromLocationId":"%s","tradeLineId":"%s"}]}
                        """.formatted(
                                today(), purchase, loanLine, first, purchaseLine)))
                .hasStatus(HttpStatus.CREATED);
        MvcTestResult unknown = valuation("");
        assertThat(unknown)
                .bodyJson()
                .extractingPath("$.data.items[0].quantity")
                .isEqualTo(4);
        assertThat(unknown)
                .bodyJson()
                .extractingPath("$.data.items[0].unknownQuantity")
                .isEqualTo(2);
        assertThat(unknown)
                .bodyJson()
                .extractingPath("$.data.items[0].amountKrw")
                .isEqualTo("200.00");

        price(purchase, purchaseLine, "300");
        MvcTestResult priced = valuation("");
        assertThat(priced)
                .bodyJson()
                .extractingPath("$.data.items[0].unknownQuantity")
                .isEqualTo(0);
        assertThat(priced)
                .bodyJson()
                .extractingPath("$.data.items[0].movingAverageKrw")
                .isEqualTo("200.0000");
        assertThat(priced)
                .bodyJson()
                .extractingPath("$.data.items[0].amountKrw")
                .isEqualTo("800.00");
    }

    @Test
    void 기준일이_미래면_400() {
        MvcTestResult result = valuation("&asOfDate=" + today().plusDays(1));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("asOfDate");
    }

    @Test
    void CO4_발주_없이_입고한_재고에_단가를_넣으면_평가에_들어간다() {
        openWithCost(4, "100");
        String transaction = unplanned(1);
        String cost = "/api/v1/cost/unplanned-receipt-cost";

        assertThat(valuation("&unknownOnly=true"))
                .bodyJson()
                .extractingPath("$.data.items[0].unknownQuantity")
                .isEqualTo(1);
        MvcTestResult rows = fixtures.get(manager, cost + "?missing=true&transactionId=" + transaction);
        assertThat(rows).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        String entry = read(rows, "$.data.items[0].ledgerEntryId");
        assertThat(fixtures.get(manager, "/api/v1/cost/opening-cost?transactionId=" + transaction))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(0);

        // 초기 재고 단가로는 넣을 수 없고, 귀속 기준은 입고일뿐이다
        String line = "{\"lines\":[{\"ledgerEntryId\":\"%s\",\"unitCost\":\"600\"%s}]}";
        assertThat(patch("/api/v1/cost/opening-cost", line.formatted(entry, "")))
                .hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(patch(
                        cost,
                        line.formatted(
                                entry, ",\"attributionBasis\":\"MANUAL\",\"attributionDate\":\"" + today() + "\"")))
                .hasStatus(HttpStatus.BAD_REQUEST);
        Cookie costOnly = logins.loginWithPermissions("COST_VIEW", "COST_EDIT");
        assertThat(mvc.patch()
                        .uri(cost)
                        .cookie(costOnly)
                        .with(xsrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(line.formatted(entry, ""))
                        .exchange())
                .hasStatus(HttpStatus.FORBIDDEN);

        MvcTestResult added = patch(cost, line.formatted(entry, ""));
        assertThat(added).hasStatus(HttpStatus.OK);
        assertThat(added)
                .bodyJson()
                .extractingPath("$.data[0].attributionBasis")
                .isEqualTo("RECEIPT_DATE");
        assertThat(added).bodyJson().extractingPath("$.data[0].amountKrw").isEqualTo("600.00");

        MvcTestResult valued = valuation("");
        assertThat(valued)
                .bodyJson()
                .extractingPath("$.data.items[0].unknownQuantity")
                .isEqualTo(0);
        assertThat(valued)
                .bodyJson()
                .extractingPath("$.data.items[0].movingAverageKrw")
                .isEqualTo("200.0000");
        assertThat(valued)
                .bodyJson()
                .extractingPath("$.data.items[0].amountKrw")
                .isEqualTo("1000.00");
        MvcTestResult none = valuation("&unknownOnly=true");
        assertThat(none).bodyJson().extractingPath("$.data.totalCount").isEqualTo(0);
        assertThat(none).bodyJson().extractingPath("$.data.totalKrw").isEqualTo("0.00");

        MvcTestResult changes =
                fixtures.get(manager, "/api/v1/cost/change?targetType=UNPLANNED_RECEIPT_COST&targetId=" + entry);
        assertThat(changes)
                .bodyJson()
                .extractingPath("$.data.items[0].link.type")
                .isEqualTo("STOCK_TRANSACTION");
        assertThat(changes).bodyJson().extractingPath("$.data.items[0].link.id").isEqualTo(transaction);
        assertThat(changes)
                .bodyJson()
                .extractingPath("$.data.items[0].fields[0].field")
                .isEqualTo("unitCost");
    }

    @Test
    void CO3_평가액은_고른_항목으로_정렬한다() {
        UUID place = fixtures.internalLocation();
        UUID cheap = fixtures.product(false);
        UUID dear = fixtures.product(false);
        UUID unknown = fixtures.product(false);
        open(cheap, place, 1, "100");
        open(dear, place, 1, "900");
        fixtures.open(manager, unknown, place, 3, null);
        String byPlace = VALUATION + "?warehouseId=" + warehouseOf(place);

        List<String> byAmount =
                read(fixtures.get(manager, byPlace + "&sort=amountKrw,desc"), "$.data.items[*].product.id");
        assertThat(byAmount).containsExactly(dear.toString(), cheap.toString(), unknown.toString());
        // 단가 모름은 오름차순·내림차순 모두 뒤에 둔다
        List<String> byAverage =
                read(fixtures.get(manager, byPlace + "&sort=movingAverageKrw,asc"), "$.data.items[*].product.id");
        assertThat(byAverage).containsExactly(cheap.toString(), dear.toString(), unknown.toString());
        List<String> byUnknown =
                read(fixtures.get(manager, byPlace + "&sort=unknownQuantity,desc"), "$.data.items[*].product.id");
        assertThat(byUnknown.getFirst()).isEqualTo(unknown.toString());
        List<String> unknownOnly =
                read(fixtures.get(manager, byPlace + "&unknownOnly=true"), "$.data.items[*].product.id");
        assertThat(unknownOnly).containsExactly(unknown.toString());
        MvcTestResult wrong = fixtures.get(manager, byPlace + "&sort=wrong");
        assertThat(wrong).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(wrong).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("sort");
    }

    // ---- 도움 ----

    private void open(UUID productId, UUID location, int quantity, String unitCost) {
        String entry = read(fixtures.open(manager, productId, location, quantity, null), "$.data.lines[0].id");
        assertThat(patch("/api/v1/cost/opening-cost", """
                        {"lines":[{"ledgerEntryId":"%s","unitCost":"%s"}]}
                        """.formatted(entry, unitCost)))
                .hasStatus(HttpStatus.OK);
    }

    private MvcTestResult valuation(String query) {
        return fixtures.get(manager, VALUATION + "?productId={id}" + query, product);
    }

    private void openWithCost(int quantity, String unitCost) {
        String entry = read(fixtures.open(manager, product, first, quantity, null), "$.data.lines[0].id");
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

    private void receive(UUID document, UUID line, UUID location, int quantity) {
        assertThat(fixtures.post(manager, "/api/v1/delivery/receipt", """
                        {"businessDate":"%s","tradeDocumentId":"%s","lines":[
                         {"tradeLineId":"%s","locationId":"%s","stockCondition":"AVAILABLE","quantity":%d}]}
                        """.formatted(
                                today(), document, line, location, quantity)))
                .hasStatus(HttpStatus.CREATED);
    }

    private String unplanned(int quantity) {
        MvcTestResult result = fixtures.post(manager, "/api/v1/inventory/unplanned-receipt", """
                {"businessDate":"%s","counterpartyPartnerId":"%s","reasonCode":"MIS_SHIPMENT",
                 "reason":"샘플 도착","reviewerId":"%s","lines":[{"productId":"%s","locationId":"%s","quantity":%d}]}
                """.formatted(
                        today(), fixtures.partner(), logins.approver(), product, first, quantity));
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return read(result, "$.data.transaction.id");
    }

    private void issue(UUID document, UUID line, int quantity) {
        assertThat(fixtures.post(
                        manager, "/api/v1/delivery/issue", """
                        {"businessDate":"%s","tradeDocumentId":"%s","lines":[
                         {"tradeLineId":"%s","locationId":"%s","quantity":%d}]}
                        """.formatted(today(), document, line, first, quantity)))
                .hasStatus(HttpStatus.CREATED);
    }

    private UUID warehouseOf(UUID location) {
        return jdbc.sql("SELECT warehouse_id FROM warehouse.locations WHERE id = :id")
                .param("id", location)
                .query(UUID.class)
                .single();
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

    private UUID document(String tradeType) {
        UUID project =
                jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, created_by)
                        VALUES (:code, '평가 시험', uuidv7()) RETURNING id
                        """).param("code", newCode("V-")).query(UUID.class).single();
        return jdbc.sql("""
                        INSERT INTO project.trade_documents
                            (project_id, trade_type, partner_id, document_no, document_date, status, created_by)
                        VALUES (:project, :type, :partner, :no, :date, 'CONFIRMED', uuidv7()) RETURNING id
                        """)
                .param("project", project)
                .param("type", tradeType)
                .param("partner", fixtures.partner())
                .param("no", newCode("VD-"))
                .param("date", LocalDate.now())
                .query(UUID.class)
                .single();
    }

    private UUID line(UUID document, int quantity) {
        return jdbc.sql("""
                        INSERT INTO project.trade_lines (document_id, line_no, product_id, quantity, route, created_by)
                        VALUES (:document, 1, :product, :quantity, 'WAREHOUSE', uuidv7()) RETURNING id
                        """)
                .param("document", document)
                .param("product", product)
                .param("quantity", quantity)
                .query(UUID.class)
                .single();
    }
}
