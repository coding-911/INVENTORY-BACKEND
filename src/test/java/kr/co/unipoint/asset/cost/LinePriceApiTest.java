package kr.co.unipoint.asset.cost;

import static kr.co.unipoint.asset.support.StockFixtures.today;
import static kr.co.unipoint.asset.support.TestLogins.xsrf;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.support.StockFixtures;
import kr.co.unipoint.asset.support.TestLogins;
import kr.co.unipoint.asset.support.TestcontainersConfiguration;
import org.junit.jupiter.api.AfterEach;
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

/** 거래 문서 품목 단가 (API 목록 "거래 문서 품목 단가 넣기·고치기·비우기", #73·#103, INV-50·67·83·85). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LinePriceApiTest {

    private static final String PRICE = "/api/v1/cost/trade-document/{id}/line-price";
    private static final String DOCUMENT = "/api/v1/project/trade-document/{id}";
    /** 잠금 테스트에 쓰는 지난 달. 다른 테스트의 업무 날짜와 겹치지 않는다. */
    private static final String CLOSED = "2001-03";

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    StockFixtures fixtures;
    TestLogins logins;
    Cookie editor;
    UUID project;
    UUID partner;
    UUID product;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        editor = logins.loginWithPermissions("DOCUMENT_MANAGE", "COST_VIEW", "COST_EDIT");
        project = jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, status, created_by)
                        VALUES (:code, '단가 시험', 'ACTIVE', uuidv7()) RETURNING id
                        """)
                .param("code", StockFixtures.newCode("LP-"))
                .query(UUID.class)
                .single();
        partner = fixtures.partner();
        product = fixtures.product(false);
    }

    @AfterEach
    void reopen() {
        jdbc.sql("DELETE FROM inventory.period_closings WHERE period = :period")
                .param("period", CLOSED)
                .update();
    }

    @Test
    void INV50_보기는_COST_VIEW_바꾸기는_DOCUMENT_MANAGE와_COST_EDIT() {
        UUID document = document("DRAFT", LocalDate.of(2026, 11, 1));
        UUID line = line(document, 1, 3);
        Cookie manager = logins.loginWithPermissions("DOCUMENT_MANAGE");
        Cookie costOnly = logins.loginWithPermissions("COST_VIEW", "COST_EDIT");

        assertThat(fixtures.get(manager, PRICE, document)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(patch(costOnly, document, price(line, "1000", null))).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.get(editor, PRICE, document)).hasStatus(HttpStatus.OK);
        assertThat(fixtures.get(editor, PRICE, UUID.randomUUID())).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void INV83_넣고_고치고_비우면_금액과_변경_이력이_남는다() {
        UUID document = document("DRAFT", LocalDate.of(2026, 11, 1));
        UUID line = line(document, 1, 3);
        UUID other = line(document, 2, 1);

        MvcTestResult added = patch(editor, document, price(line, "1500.5", null));

        assertThat(added).hasStatus(HttpStatus.OK);
        assertThat(added).bodyJson().extractingPath("$.data.lines[0].unitPrice").isEqualTo("1500.5000");
        assertThat(added).bodyJson().extractingPath("$.data.lines[0].currency").isEqualTo("KRW");
        assertThat(added).bodyJson().extractingPath("$.data.lines[0].amountKrw").isEqualTo("4502.00");
        assertThat(added)
                .bodyJson()
                .extractingPath("$.data.lines[0].attributionPeriod")
                .isEqualTo("2026-11");
        assertThat(added).bodyJson().extractingPath("$.data.lines[0].locked").isEqualTo(false);
        assertThat(added)
                .bodyJson()
                .extractingPath("$.data.lines[1].tradeLineId")
                .isEqualTo(other.toString());
        assertThat(added).bodyJson().extractingPath("$.data.lines[1].unitPrice").isNull();
        assertThat(added).bodyJson().extractingPath("$.data.totalAmountKrw").isEqualTo("4502.00");
        assertThat(added).bodyJson().extractingPath("$.data.missingCount").isEqualTo(1);
        assertThat(changes(line)).containsExactly("unitPrice:null>1500.5");

        MvcTestResult foreign = patch(editor, document, """
                {"lines":[{"tradeLineId":"%s","unitPrice":"10","currency":"%s","exchangeRate":"1350.5",
                 "exchangeRateDate":"2026-11-02","taxType":"ZERO_RATED","version":0}]}
                """.formatted(line, activeCurrency()));

        assertThat(foreign).hasStatus(HttpStatus.OK);
        assertThat(foreign)
                .bodyJson()
                .extractingPath("$.data.lines[0].unitPriceKrw")
                .isEqualTo("13505.0000");
        assertThat(foreign)
                .bodyJson()
                .extractingPath("$.data.lines[0].amountKrw")
                .isEqualTo("40515.00");
        assertThat(foreign).bodyJson().extractingPath("$.data.lines[0].version").isEqualTo(1);
        assertThat(changes(line))
                .contains(
                        "unitPrice:1500.5>10",
                        "currency:KRW>" + activeCurrency(),
                        "exchangeRate:1>1350.5",
                        "exchangeRateDate:null>2026-11-02",
                        "taxType:null>ZERO_RATED");

        MvcTestResult cleared = patch(editor, document, """
                {"lines":[{"tradeLineId":"%s","unitPrice":null,"version":1}]}
                """.formatted(line));

        assertThat(cleared).hasStatus(HttpStatus.OK);
        assertThat(cleared)
                .bodyJson()
                .extractingPath("$.data.lines[0].unitPrice")
                .isNull();
        assertThat(cleared).bodyJson().extractingPath("$.data.missingCount").isEqualTo(2);
        assertThat(jdbc.sql("SELECT count(*) FROM cost.line_prices WHERE trade_line_id = :id")
                        .param("id", line)
                        .query(Integer.class)
                        .single())
                .isZero();
        assertThat(changes(line)).contains("unitPrice:10>null", "currency:" + activeCurrency() + ">null");
    }

    @Test
    void INV67_취소된_문서는_안_되고_확정_문서에서_넣은_단가를_바꾸려면_사유가_필요하다() {
        UUID cancelled = document("CANCELLED", LocalDate.of(2026, 11, 1));
        UUID cancelledLine = line(cancelled, 1, 1);
        UUID confirmed = document("CONFIRMED", LocalDate.of(2026, 11, 1));
        UUID line = line(confirmed, 1, 1);

        assertThat(patch(editor, cancelled, price(cancelledLine, "1", null)))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("TRADE_DOCUMENT_STATE_INVALID");
        assertThat(patch(editor, confirmed, price(line, "100", null))).hasStatus(HttpStatus.OK);
        MvcTestResult noReason = patch(editor, confirmed, price(line, "200", 0));
        assertThat(noReason).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("reason");
        MvcTestResult withReason = patch(editor, confirmed, """
                {"lines":[{"tradeLineId":"%s","unitPrice":"200","version":0}],"reason":"공급사 단가 정정"}
                """.formatted(line));
        assertThat(withReason).hasStatus(HttpStatus.OK);
        assertThat(jdbc.sql("""
                        SELECT reason FROM cost.cost_changes WHERE target_id = :id AND new_value = '200'
                        """).param("id", line).query(String.class).single()).isEqualTo("공급사 단가 정정");
    }

    @Test
    void 통화_환율_귀속일_품목_version을_검사한다() {
        UUID document = document("DRAFT", LocalDate.of(2026, 11, 1));
        UUID line = line(document, 1, 1);
        UUID elsewhere = line(document("DRAFT", LocalDate.of(2026, 11, 1)), 1, 1);
        String inactive = currency(false);

        assertThat(patch(editor, document, """
                {"lines":[{"tradeLineId":"%s","unitPrice":"1","exchangeRate":"2"}]}
                """.formatted(line)))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("EXCHANGE_RATE_INVALID");
        assertThat(patch(editor, document, """
                {"lines":[{"tradeLineId":"%s","unitPrice":"1","currency":"%s","exchangeRate":"10",
                 "exchangeRateDate":"2026-11-01"}]}
                """.formatted(line, inactive)))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("CURRENCY_INACTIVE");
        assertThat(patch(editor, document, """
                {"lines":[{"tradeLineId":"%s","unitPrice":"1","currency":"%s","exchangeRate":"10"}]}
                """.formatted(line, activeCurrency())))
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("lines[0].exchangeRateDate");
        assertThat(patch(editor, document, """
                {"lines":[{"tradeLineId":"%s","unitPrice":"1","attributionBasis":"MANUAL"}]}
                """.formatted(line)))
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("lines[0].attributionDate");
        assertThat(patch(editor, document, price(elsewhere, "1", null)))
                .bodyJson()
                .extractingPath("$.data.errors[0].code")
                .isEqualTo("NOT_IN_DOCUMENT");
        assertThat(patch(editor, document, price(line, "-1", null))).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(patch(editor, document, price(line, "1", 0))).hasStatus(HttpStatus.CONFLICT);
        assertThat(patch(editor, document, price(line, "1", null))).hasStatus(HttpStatus.OK);
        assertThat(patch(editor, document, price(line, "2", null))).hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void INV85_귀속월이_마감되면_처음_넣기만_되고_바꾸기_비우기_마감된_달로_옮기기는_안_된다() {
        UUID closedDocument = document("CONFIRMED", LocalDate.of(2001, 3, 15));
        UUID line = line(closedDocument, 1, 2);
        UUID openDocument = document("CONFIRMED", LocalDate.of(2026, 11, 1));
        UUID openLine = line(openDocument, 1, 1);
        assertThat(patch(editor, openDocument, price(openLine, "10", null))).hasStatus(HttpStatus.OK);
        close(CLOSED);

        MvcTestResult first = patch(editor, closedDocument, price(line, "100", null));
        assertThat(first).hasStatus(HttpStatus.OK);
        assertThat(first).bodyJson().extractingPath("$.data.lines[0].locked").isEqualTo(true);
        MvcTestResult change = patch(editor, closedDocument, """
                {"lines":[{"tradeLineId":"%s","unitPrice":"200","version":0}],"reason":"정정"}
                """.formatted(line));
        MvcTestResult clear = patch(editor, closedDocument, """
                {"lines":[{"tradeLineId":"%s","unitPrice":null,"version":0}],"reason":"정정"}
                """.formatted(line));
        MvcTestResult move = patch(editor, openDocument, """
                {"lines":[{"tradeLineId":"%s","unitPrice":"10","attributionBasis":"MANUAL",
                 "attributionDate":"2001-03-31","version":0}],"reason":"귀속 옮김"}
                """.formatted(openLine));

        assertThat(change).bodyJson().extractingPath("$.code").isEqualTo("PERIOD_CLOSED");
        assertThat(change).bodyJson().extractingPath("$.data.invariant").isEqualTo("INV-85");
        assertThat(clear).bodyJson().extractingPath("$.code").isEqualTo("PERIOD_CLOSED");
        assertThat(move).bodyJson().extractingPath("$.code").isEqualTo("PERIOD_CLOSED");
    }

    @Test
    void INV85_마감된_달에_귀속된_단가가_있으면_문서_일자_수량_취소를_막는다() {
        UUID document = document("CONFIRMED", LocalDate.of(2001, 3, 15));
        UUID line = line(document, 1, 2);
        assertThat(patch(editor, document, price(line, "100", null))).hasStatus(HttpStatus.OK);
        close(CLOSED);
        int version = jdbc.sql("SELECT version FROM project.trade_documents WHERE id = :id")
                .param("id", document)
                .query(Integer.class)
                .single();

        MvcTestResult date = mvc.patch()
                .uri(DOCUMENT, document)
                .cookie(editor)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":%d,\"documentDate\":\"2026-11-02\"}".formatted(version))
                .exchange();
        MvcTestResult quantity = mvc.patch()
                .uri(DOCUMENT, document)
                .cookie(editor)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"version":%d,"lines":[{"id":"%s","productId":"%s","quantity":3}]}
                        """.formatted(version, line, product))
                .exchange();
        MvcTestResult cancel =
                fixtures.post(editor, "/api/v1/project/trade-document/" + document + "/cancel", """
                {"version":%d,"reason":"취소"}
                """.formatted(version));

        assertThat(date).bodyJson().extractingPath("$.code").isEqualTo("PERIOD_CLOSED");
        assertThat(quantity).bodyJson().extractingPath("$.code").isEqualTo("PERIOD_CLOSED");
        assertThat(cancel).bodyJson().extractingPath("$.code").isEqualTo("PERIOD_CLOSED");
    }

    @Test
    void 마지막_처리일_기준은_처리가_없으면_귀속월이_없고_입고하면_입고일의_달이다() {
        UUID document = document("CONFIRMED", LocalDate.of(2026, 11, 1));
        UUID line = line(document, 1, 2);
        fixtures.cutover();

        MvcTestResult before = patch(editor, document, """
                {"lines":[{"tradeLineId":"%s","unitPrice":"5","attributionBasis":"FULFILLED_DATE"}]}
                """.formatted(line));
        assertThat(before)
                .bodyJson()
                .extractingPath("$.data.lines[0].attributionPeriod")
                .isNull();

        Cookie operator = logins.loginWithPermissions("STOCK_OPERATE");
        assertThat(fixtures.post(operator, "/api/v1/delivery/receipt", """
                        {"businessDate":"%s","tradeDocumentId":"%s","lines":[
                         {"tradeLineId":"%s","locationId":"%s","quantity":1}]}
                        """.formatted(
                                today(), document, line, fixtures.internalLocation())))
                .hasStatus(HttpStatus.CREATED);

        assertThat(fixtures.get(editor, PRICE, document))
                .bodyJson()
                .extractingPath("$.data.lines[0].attributionPeriod")
                .isEqualTo(YearMonth.from(today()).toString());
    }

    @Test
    void 단가가_없는_품목도_마지막_처리일을_주고_처리가_없으면_null() {
        UUID document = document("CONFIRMED", LocalDate.of(2026, 11, 1));
        UUID received = line(document, 1, 2);
        line(document, 2, 1);
        fixtures.cutover();
        Cookie operator = logins.loginWithPermissions("STOCK_OPERATE");
        assertThat(fixtures.post(operator, "/api/v1/delivery/receipt", """
                        {"businessDate":"%s","tradeDocumentId":"%s","lines":[
                         {"tradeLineId":"%s","locationId":"%s","quantity":1}]}
                        """.formatted(
                                today(), document, received, fixtures.internalLocation())))
                .hasStatus(HttpStatus.CREATED);

        MvcTestResult result = fixtures.get(editor, PRICE, document);

        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].unitPrice")
                .isNull();
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].lastFulfilledDate")
                .isEqualTo(today().toString());
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[1].lastFulfilledDate")
                .isNull();
    }

    @Test
    void RL9_거래_문서_목록은_단가_빠진_문서만_볼_수_있고_COST_VIEW가_필요하다() {
        UUID priced = document("CONFIRMED", LocalDate.of(2026, 11, 2));
        UUID pricedLine = line(priced, 1, 1);
        UUID partly = document("CONFIRMED", LocalDate.of(2026, 11, 2));
        UUID partlyFirst = line(partly, 1, 1);
        line(partly, 2, 1);
        UUID canceled = document("CANCELLED", LocalDate.of(2026, 11, 2));
        line(canceled, 1, 1);
        assertThat(patch(editor, priced, price(pricedLine, "100", null))).hasStatus(HttpStatus.OK);
        assertThat(patch(editor, partly, price(partlyFirst, "100", null))).hasStatus(HttpStatus.OK);
        String list = "/api/v1/project/trade-document?projectId=" + project;

        List<String> missing =
                StockFixtures.read(fixtures.get(editor, list + "&priceMissing=true"), "$.data.items[*].id");
        assertThat(missing).containsExactly(partly.toString());
        List<String> all = StockFixtures.read(fixtures.get(editor, list), "$.data.items[*].id");
        assertThat(all).containsExactlyInAnyOrder(priced.toString(), partly.toString(), canceled.toString());

        Cookie noCost = logins.loginWithPermissions("DOCUMENT_MANAGE");
        assertThat(fixtures.get(noCost, list + "&priceMissing=true")).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.get(noCost, list)).hasStatus(HttpStatus.OK);
    }

    private MvcTestResult patch(Cookie session, UUID document, String body) {
        return mvc.patch()
                .uri(PRICE, document)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private static String price(UUID line, String unitPrice, Integer version) {
        return """
                {"lines":[{"tradeLineId":"%s","unitPrice":"%s","version":%s}]}
                """.formatted(line, unitPrice, version);
    }

    private UUID document(String status, LocalDate date) {
        return jdbc.sql("""
                        INSERT INTO project.trade_documents
                            (project_id, trade_type, partner_id, document_no, document_date, status, created_by)
                        VALUES (:project, 'PURCHASE', :partner, :no, :date, :status, uuidv7())
                        RETURNING id
                        """)
                .param("project", project)
                .param("partner", partner)
                .param("no", StockFixtures.newCode("LP-"))
                .param("date", date)
                .param("status", status)
                .query(UUID.class)
                .single();
    }

    private UUID line(UUID document, int lineNo, int quantity) {
        return jdbc.sql("""
                        INSERT INTO project.trade_lines (document_id, line_no, product_id, quantity, route, created_by)
                        VALUES (:document, :lineNo, :product, :quantity, 'WAREHOUSE', uuidv7()) RETURNING id
                        """)
                .param("document", document)
                .param("lineNo", lineNo)
                .param("product", product)
                .param("quantity", quantity)
                .query(UUID.class)
                .single();
    }

    private List<String> changes(UUID line) {
        return jdbc.sql("""
                        SELECT field_name || ':' || coalesce(old_value, 'null') || '>' || coalesce(new_value, 'null')
                        FROM cost.cost_changes WHERE target_type = 'LINE_PRICE' AND target_id = :id
                        ORDER BY changed_at, id
                        """).param("id", line).query(String.class).list();
    }

    private void close(String period) {
        jdbc.sql("INSERT INTO inventory.period_closings (period, status, closed_at) VALUES (:period, 'CLOSED', now())")
                .param("period", period)
                .update();
    }

    /** 시험용으로 켠 외화. */
    private String activeCurrency() {
        return currencyCode("QQA", true);
    }

    private String currency(boolean active) {
        return currencyCode(active ? "QQA" : "QQB", active);
    }

    private String currencyCode(String code, boolean active) {
        jdbc.sql("""
                        INSERT INTO cost.currencies (code, name, minor_unit, is_active) VALUES (:code, '시험 통화', 2, :active)
                        ON CONFLICT (code) DO UPDATE SET is_active = :active
                        """).param("code", code).param("active", active).update();
        return code;
    }
}
