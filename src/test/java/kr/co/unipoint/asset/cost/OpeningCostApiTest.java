package kr.co.unipoint.asset.cost;

import static kr.co.unipoint.asset.support.StockFixtures.read;
import static kr.co.unipoint.asset.support.TestLogins.xsrf;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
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

/** 초기 재고 단가 (API 목록 "초기 재고 단가 넣기·고치기·비우기", #81·#103, INV-50·74·85). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class OpeningCostApiTest {

    private static final String COST = "/api/v1/cost/opening-cost";
    private static final String CLOSED = "2001-04";

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    StockFixtures fixtures;
    TestLogins logins;
    Cookie editor;
    UUID product;
    String itemCode;
    UUID entry;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        editor = logins.loginWithPermissions("STOCK_ADJUST", "COST_VIEW", "COST_EDIT");
        fixtures.cutover();
        product = fixtures.product(false);
        itemCode = jdbc.sql("SELECT item_code FROM product.products WHERE id = :id")
                .param("id", product)
                .query(String.class)
                .single();
        MvcTestResult opened = fixtures.open(editor, product, fixtures.internalLocation(), 4, null);
        entry = UUID.fromString(read(opened, "$.data.lines[0].id"));
    }

    @AfterEach
    void reopen() {
        jdbc.sql("DELETE FROM inventory.period_closings WHERE period = :period")
                .param("period", CLOSED)
                .update();
    }

    @Test
    void INV74_보기는_COST_VIEW_바꾸기는_STOCK_ADJUST와_COST_EDIT() {
        Cookie adjuster = logins.loginWithPermissions("STOCK_ADJUST");
        Cookie costOnly = logins.loginWithPermissions("COST_VIEW", "COST_EDIT");

        assertThat(fixtures.get(adjuster, COST)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(patch(costOnly, cost(entry, "1000", null, null))).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(patch(editor, cost(entry, "1000", null, null))).hasStatus(HttpStatus.OK);
    }

    @Test
    void 목록은_단가가_없는_행만_볼_수_있고_넣으면_금액과_이력이_남는다() {
        MvcTestResult missing = fixtures.get(editor, COST + "?keyword={k}&missing=true", itemCode);
        assertThat(missing).bodyJson().extractingPath("$.data.items.length()").isEqualTo(1);
        assertThat(missing)
                .bodyJson()
                .extractingPath("$.data.items[0].ledgerEntryId")
                .isEqualTo(entry.toString());
        assertThat(missing)
                .bodyJson()
                .extractingPath("$.data.items[0].quantity")
                .isEqualTo(4);
        assertThat(missing)
                .bodyJson()
                .extractingPath("$.data.items[0].unitCost")
                .isNull();

        MvcTestResult added = patch(editor, """
                {"lines":[{"ledgerEntryId":"%s","unitCost":"1250.25","note":"구매 송장 평균"}]}
                """.formatted(entry));

        assertThat(added).hasStatus(HttpStatus.OK);
        assertThat(added).bodyJson().extractingPath("$.data[0].unitCost").isEqualTo("1250.2500");
        assertThat(added).bodyJson().extractingPath("$.data[0].amountKrw").isEqualTo("5001.00");
        assertThat(added)
                .bodyJson()
                .extractingPath("$.data[0].attributionBasis")
                .isEqualTo("CUTOVER_DATE");
        assertThat(added).bodyJson().extractingPath("$.data[0].version").isEqualTo(0);
        assertThat(fixtures.get(editor, COST + "?keyword={k}&missing=true", itemCode))
                .bodyJson()
                .extractingPath("$.data.items.length()")
                .isEqualTo(0);

        MvcTestResult noReason = patch(editor, cost(entry, "1300", 0, null));
        assertThat(noReason).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("reason");
        assertThat(patch(editor, cost(entry, "1300", 0, "재평가"))).hasStatus(HttpStatus.OK);
        assertThat(jdbc.sql("""
                        SELECT string_agg(field_name || ':' || coalesce(old_value, 'null') || '>'
                                          || coalesce(new_value, 'null'), ',' ORDER BY changed_at, id)
                        FROM cost.cost_changes WHERE target_type = 'OPENING_COST' AND target_id = :id
                        """).param("id", entry).query(String.class).single())
                .isEqualTo("unitCost:null>1250.25,note:null>구매 송장 평균,unitCost:1250.25>1300,note:구매 송장 평균>null");
    }

    @Test
    void 초기_재고가_아닌_원장_행은_400() {
        UUID to = fixtures.internalLocation();
        MvcTestResult moved = fixtures.transfer(
                logins.loginWithPermissions("STOCK_OPERATE"),
                StockFixtures.today(),
                product,
                jdbc.sql("SELECT location_id FROM inventory.ledger_entries WHERE id = :id")
                        .param("id", entry)
                        .query(UUID.class)
                        .single(),
                to,
                1,
                null);
        assertThat(moved).hasStatus(HttpStatus.CREATED);
        UUID transfer = UUID.fromString(read(moved, "$.data.lines[0].id"));

        MvcTestResult result = patch(editor, cost(transfer, "1", null, null));

        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
        assertThat(result).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("lines[0].ledgerEntryId");
    }

    @Test
    void INV85_마감된_달에_귀속되면_처음_넣기만_되고_바꿀_수_없다() {
        jdbc.sql("INSERT INTO inventory.period_closings (period, status, closed_at) VALUES (:p, 'CLOSED', now())")
                .param("p", CLOSED)
                .update();

        MvcTestResult first = patch(editor, """
                {"lines":[{"ledgerEntryId":"%s","unitCost":"10","attributionBasis":"MANUAL",
                 "attributionDate":"2001-04-30"}]}
                """.formatted(entry));
        assertThat(first).hasStatus(HttpStatus.OK);
        assertThat(first).bodyJson().extractingPath("$.data[0].locked").isEqualTo(true);

        MvcTestResult change = patch(editor, """
                {"lines":[{"ledgerEntryId":"%s","unitCost":"20","attributionBasis":"MANUAL",
                 "attributionDate":"2001-04-30","version":0}],"reason":"정정"}
                """.formatted(entry));
        assertThat(change).bodyJson().extractingPath("$.code").isEqualTo("PERIOD_CLOSED");
    }

    private MvcTestResult patch(Cookie session, String body) {
        return mvc.patch()
                .uri(COST)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private static String cost(UUID entry, String unitCost, Integer version, String reason) {
        return """
                {"lines":[{"ledgerEntryId":"%s","unitCost":"%s","version":%s}],"reason":%s}
                """.formatted(entry, unitCost, version, reason == null ? "null" : "\"" + reason + "\"");
    }
}
