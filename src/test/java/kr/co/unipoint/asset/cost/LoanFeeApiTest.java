package kr.co.unipoint.asset.cost;

import static kr.co.unipoint.asset.support.TestLogins.xsrf;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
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

/** 빌려준 대차의 대여료 (API 목록 "대여료", "대여료 넣기·고치기·비우기 (빌려준 경우)", INV-68·85, #92·#103). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LoanFeeApiTest {

    private static final String FEE = "/api/v1/cost/loan-fee/{id}";
    /** 잠금 테스트에 쓰는 지난 달. 다른 테스트의 업무 날짜와 겹치지 않는다. */
    private static final String CLOSED = "2001-06";

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    StockFixtures fixtures;
    TestLogins logins;
    Cookie editor;
    UUID partner;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        editor = logins.loginWithPermissions("STOCK_OPERATE", "COST_VIEW", "COST_EDIT");
        partner = fixtures.partner();
    }

    @AfterEach
    void reopen() {
        jdbc.sql("DELETE FROM inventory.period_closings WHERE period = :period")
                .param("period", CLOSED)
                .update();
    }

    @Test
    void 보기는_COST_VIEW_바꾸기는_STOCK_OPERATE와_COST_EDIT() {
        UUID loan = loan("OUT", null);
        Cookie operator = logins.loginWithPermissions("STOCK_OPERATE", "COST_VIEW");
        Cookie noView = logins.loginWithPermissions("STOCK_OPERATE", "COST_EDIT");

        assertThat(patch(operator, loan, "{\"amount\":\"1000\"}")).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.get(noView, FEE, loan)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.get(editor, FEE, UUID.randomUUID())).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void INV68_빌려준_대차만_넣고_고치고_비울_수_있다() {
        UUID borrowed = loan("IN", null);
        UUID lent = loan("OUT", null);

        assertThat(fixtures.get(editor, FEE, borrowed))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("LOAN_STATE_INVALID");
        assertThat(patch(editor, borrowed, "{\"amount\":\"1000\"}"))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("LOAN_STATE_INVALID");
        MvcTestResult empty = fixtures.get(editor, FEE, lent);
        assertThat(empty).bodyJson().extractingPath("$.data.amount").isNull();
        assertThat(empty).bodyJson().extractingPath("$.data.version").isNull();

        MvcTestResult added = patch(editor, lent, "{\"amount\":\"300000\"}");
        assertThat(added).hasStatus(HttpStatus.OK);
        assertThat(added).bodyJson().extractingPath("$.data.amountKrw").isEqualTo("300000.00");
        assertThat(added).bodyJson().extractingPath("$.data.attributionBasis").isEqualTo("SETTLED_DATE");
        assertThat(added).bodyJson().extractingPath("$.data.attributionPeriod").isNull();
        assertThat(added).bodyJson().extractingPath("$.data.version").isEqualTo(0);
        assertThat(patch(editor, lent, "{\"amount\":\"400000\"}")).hasStatus(HttpStatus.CONFLICT);
        assertThat(patch(editor, lent, "{\"amount\":\"400000\",\"version\":0}"))
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("reason");
        MvcTestResult changed = patch(editor, lent, "{\"amount\":\"400000\",\"version\":0,\"reason\":\"재협의\"}");
        assertThat(changed).bodyJson().extractingPath("$.data.version").isEqualTo(1);
        MvcTestResult cleared = patch(editor, lent, "{\"amount\":null,\"version\":1,\"reason\":\"무상\"}");
        assertThat(cleared).bodyJson().extractingPath("$.data.amount").isNull();
        assertThat(jdbc.sql("SELECT count(*) FROM cost.loan_fees WHERE loan_document_id = :id")
                        .param("id", lent)
                        .query(Integer.class)
                        .single())
                .isZero();
        assertThat(changes(lent)).contains("amount:null>300000", "amount:300000>400000", "amount:400000>null");
    }

    @Test
    void 기한_기준은_기한이_있어야_하고_마지막_정산일_기준은_정산하면_귀속월이_생긴다() {
        UUID noDue = loan("OUT", null);
        UUID lent = loan("OUT", LocalDate.of(2026, 12, 20));

        assertThat(patch(editor, noDue, "{\"amount\":\"1\",\"attributionBasis\":\"DUE_DATE\"}"))
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("attributionBasis");
        assertThat(patch(editor, lent, "{\"amount\":\"1\",\"attributionBasis\":\"DUE_DATE\"}"))
                .bodyJson()
                .extractingPath("$.data.attributionPeriod")
                .isEqualTo("2026-12");
        settle(lent, LocalDate.of(2026, 11, 30));
        assertThat(patch(editor, lent, "{\"amount\":\"1\",\"version\":0,\"reason\":\"기준 바꿈\"}"))
                .bodyJson()
                .extractingPath("$.data.attributionPeriod")
                .isEqualTo("2026-11");
    }

    @Test
    void INV85_귀속월이_마감되면_바꾸거나_비울_수_없고_마감된_달로_옮길_수_없다() {
        UUID locked = loan("OUT", null);
        UUID open = loan("OUT", null);
        settle(locked, LocalDate.of(2001, 6, 15));
        assertThat(patch(editor, locked, "{\"amount\":\"100\"}")).hasStatus(HttpStatus.OK);
        assertThat(patch(editor, open, "{\"amount\":\"100\"}")).hasStatus(HttpStatus.OK);
        close(CLOSED);

        assertThat(fixtures.get(editor, FEE, locked))
                .bodyJson()
                .extractingPath("$.data.locked")
                .isEqualTo(true);
        assertThat(patch(editor, locked, "{\"amount\":null,\"version\":0,\"reason\":\"정정\"}"))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("PERIOD_CLOSED");
        assertThat(patch(editor, open, """
                        {"amount":"100","attributionBasis":"MANUAL","attributionDate":"2001-06-30","version":0,
                         "reason":"옮김"}
                        """)).bodyJson().extractingPath("$.code").isEqualTo("PERIOD_CLOSED");
        // 비어 있던 대여료를 처음 넣는 것은 마감된 달에도 된다(품목 단가와 같다).
        UUID empty = loan("OUT", null);
        settle(empty, LocalDate.of(2001, 6, 20));
        assertThat(patch(editor, empty, "{\"amount\":\"100\"}"))
                .bodyJson()
                .extractingPath("$.data.locked")
                .isEqualTo(true);
    }

    private MvcTestResult patch(Cookie session, UUID loan, String body) {
        return mvc.patch()
                .uri(FEE, loan)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private UUID loan(String direction, LocalDate dueDate) {
        return jdbc.sql("""
                        INSERT INTO loan.loan_documents
                            (loan_no, direction, partner_id, settlement_method, due_date, approval_status, created_by)
                        VALUES (:no, :direction, :partner, 'RETURN_ORIGINAL', :due, :approval, uuidv7()) RETURNING id
                        """)
                .param("no", StockFixtures.newCode("LF-"))
                .param("direction", direction)
                .param("partner", partner)
                .param("due", dueDate)
                .param("approval", "OUT".equals(direction) ? "APPROVED" : null)
                .query(UUID.class)
                .single();
    }

    /** 반영된 정산 하나를 바로 넣는다. */
    private void settle(UUID loan, LocalDate date) {
        UUID product = fixtures.product(false);
        UUID line = jdbc.sql("""
                        INSERT INTO loan.loan_lines (loan_id, line_no, product_id, quantity, moved_quantity, settled_quantity)
                        VALUES (:loan, 1, :product, 1, 1, 1) RETURNING id
                        """)
                .param("loan", loan)
                .param("product", product)
                .query(UUID.class)
                .single();
        jdbc.sql("""
                        INSERT INTO loan.loan_settlements
                            (loan_line_id, settled_date, method, quantity, settled_product_id, created_by)
                        VALUES (:line, :date, 'RETURN_ORIGINAL', 1, :product, uuidv7())
                        """)
                .param("line", line)
                .param("date", date)
                .param("product", product)
                .update();
    }

    private List<String> changes(UUID loan) {
        return jdbc.sql("""
                        SELECT field_name || ':' || coalesce(old_value, 'null') || '>' || coalesce(new_value, 'null')
                        FROM cost.cost_changes WHERE target_type = 'LOAN_FEE' AND target_id = :id
                        ORDER BY changed_at, id
                        """).param("id", loan).query(String.class).list();
    }

    private void close(String period) {
        jdbc.sql("INSERT INTO inventory.period_closings (period, status, closed_at) VALUES (:period, 'CLOSED', now())")
                .param("period", period)
                .update();
    }
}
