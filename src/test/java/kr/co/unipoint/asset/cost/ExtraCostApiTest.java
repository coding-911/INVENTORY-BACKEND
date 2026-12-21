package kr.co.unipoint.asset.cost;

import static kr.co.unipoint.asset.support.TestLogins.xsrf;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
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

/** 부대비용 (API 목록 "부대비용 목록·넣기·상세·고치기·삭제", #91·#92·#103, INV-82·83·85). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ExtraCostApiTest {

    private static final String COSTS = "/api/v1/cost/extra-cost";
    private static final String COST = "/api/v1/cost/extra-cost/{id}";
    /** 잠금 테스트에 쓰는 지난 달. 다른 테스트의 업무 날짜와 겹치지 않는다. */
    private static final String CLOSED = "2001-05";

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

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        editor = logins.loginWithPermissions("DOCUMENT_MANAGE", "COST_VIEW", "COST_EDIT");
        project = project();
        partner = fixtures.partner();
    }

    @AfterEach
    void reopen() {
        jdbc.sql("DELETE FROM inventory.period_closings WHERE period = :period")
                .param("period", CLOSED)
                .update();
    }

    @Test
    void INV83_보기는_COST_VIEW_바꾸기는_DOCUMENT_MANAGE와_COST_EDIT() {
        Cookie manager = logins.loginWithPermissions("DOCUMENT_MANAGE", "COST_VIEW");
        Cookie costOnly = logins.loginWithPermissions("COST_VIEW", "COST_EDIT");
        Cookie noView = logins.loginWithPermissions("DOCUMENT_MANAGE", "COST_EDIT");

        assertThat(fixtures.post(manager, COSTS, UUID.randomUUID(), shipping("1000", "2026-12-01")))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.post(costOnly, COSTS, UUID.randomUUID(), shipping("1000", "2026-12-01")))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.get(noView, COSTS)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.get(editor, COST, UUID.randomUUID())).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void 넣고_고치고_지우면_목록_합계와_변경_이력이_바뀐다() {
        MvcTestResult created = fixtures.post(editor, COSTS, UUID.randomUUID(), shipping("150000", "2026-12-01"));
        assertThat(created).hasStatus(HttpStatus.CREATED);
        assertThat(created).bodyJson().extractingPath("$.data.amount").isEqualTo("150000.0000");
        assertThat(created).bodyJson().extractingPath("$.data.amountKrw").isEqualTo("150000.00");
        assertThat(created)
                .bodyJson()
                .extractingPath("$.data.attributionPeriod")
                .isEqualTo("2026-12");
        assertThat(created).bodyJson().extractingPath("$.data.project.id").isEqualTo(project.toString());
        UUID id = UUID.fromString(StockFixtures.read(created, "$.data.id"));
        assertThat(fixtures.post(editor, COSTS, UUID.randomUUID(), """
                        {"projectId":"%s","costType":"OTHER","amount":"10.5","currency":"%s","exchangeRate":"1350",
                         "exchangeRateDate":"2026-12-01","costDate":"2026-12-02"}
                        """.formatted(project, currency("QQC"))))
                .bodyJson()
                .extractingPath("$.data.amountKrw")
                .isEqualTo("14175.00");

        MvcTestResult list = fixtures.get(editor, COSTS + "?projectId=" + project);
        assertThat(list).bodyJson().extractingPath("$.data.totalCount").isEqualTo(2);
        assertThat(list).bodyJson().extractingPath("$.data.totalKrw").isEqualTo("164175.00");
        assertThat(list).bodyJson().extractingPath("$.data.items[0].costType").isEqualTo("OTHER");
        assertThat(fixtures.get(editor, COSTS + "?projectId=" + project + "&costType=SHIPPING"))
                .bodyJson()
                .extractingPath("$.data.totalKrw")
                .isEqualTo("150000.00");
        assertThat(changes(id)).contains("costType:null>SHIPPING", "amount:null>150000", "costDate:null>2026-12-01");

        String update = """
                {"costType":"INSTALL","amount":"200000","costDate":"2026-12-01","version":0%s}
                """;
        assertThat(patch(id, update.formatted("")))
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("reason");
        MvcTestResult updated = patch(id, update.formatted(",\"reason\":\"견적 정정\""));
        assertThat(updated).hasStatus(HttpStatus.OK);
        assertThat(updated).bodyJson().extractingPath("$.data.version").isEqualTo(1);
        assertThat(changes(id)).contains("costType:SHIPPING>INSTALL", "amount:150000>200000");
        assertThat(patch(id, update.formatted(",\"reason\":\"x\""))).hasStatus(HttpStatus.CONFLICT);

        assertThat(delete(id, "{\"version\":1}"))
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("reason");
        assertThat(delete(id, "{\"version\":1,\"reason\":\"중복 입력\"}")).hasStatus(HttpStatus.OK);
        assertThat(fixtures.get(editor, COST, id)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(fixtures.get(editor, COSTS + "?projectId=" + project))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(1);
        assertThat(changes(id)).contains("amount:200000>null");
    }

    @Test
    void INV82_대여료는_빌려_온_대차_문서가_있어야_한다() {
        UUID in = loan("IN", null);
        UUID out = loan("OUT", "APPROVED");
        String rental = """
                {"projectId":"%s","costType":"RENTAL","amount":"50000","costDate":"2026-12-01"%s}
                """;

        assertThat(fixtures.post(editor, COSTS, UUID.randomUUID(), rental.formatted(project, "")))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("RENTAL_LOAN_REQUIRED");
        assertThat(fixtures.post(
                        editor,
                        COSTS,
                        UUID.randomUUID(),
                        rental.formatted(project, ",\"loanDocumentId\":\"" + out + "\"")))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("RENTAL_LOAN_REQUIRED");
        MvcTestResult ok = fixtures.post(
                editor, COSTS, UUID.randomUUID(), rental.formatted(project, ",\"loanDocumentId\":\"" + in + "\""));
        assertThat(ok).hasStatus(HttpStatus.CREATED);
        assertThat(ok)
                .bodyJson()
                .extractingPath("$.data.loanDocument.direction")
                .isEqualTo("IN");
        assertThat(fixtures.get(editor, COSTS + "?loanDocumentId=" + in))
                .bodyJson()
                .extractingPath("$.data.totalKrw")
                .isEqualTo("50000.00");
    }

    @Test
    void 프로젝트_거래_문서_날짜_소수_자리를_검사한다() {
        UUID other = project();
        UUID otherDocument = document(other);

        assertThat(fixtures.post(editor, COSTS, UUID.randomUUID(), """
                        {"projectId":"%s","costType":"OTHER","amount":"1","costDate":"2026-12-01","tradeDocumentId":"%s"}
                        """.formatted(project, otherDocument)))
                .bodyJson()
                .extractingPath("$.data.errors[0].code")
                .isEqualTo("OTHER_PROJECT");
        jdbc.sql("UPDATE project.projects SET deleted_at = now() WHERE id = :id")
                .param("id", other)
                .update();
        assertThat(fixtures.post(editor, COSTS, UUID.randomUUID(), """
                        {"projectId":"%s","costType":"OTHER","amount":"1","costDate":"2026-12-01"}
                        """.formatted(other)))
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("projectId");
        assertThat(fixtures.post(
                        editor,
                        COSTS,
                        UUID.randomUUID(),
                        shipping("1", StockFixtures.today().plusDays(2).toString())))
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("costDate");
        assertThat(fixtures.post(editor, COSTS, UUID.randomUUID(), shipping("1.5", "2026-12-01")))
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("amount");
        assertThat(fixtures.post(editor, COSTS, UUID.randomUUID(), shipping("0", "2026-12-01")))
                .hasStatus(HttpStatus.BAD_REQUEST);
        MvcTestResult linked =
                fixtures.post(editor, COSTS, UUID.randomUUID(), """
                {"projectId":"%s","costType":"OTHER","amount":"1","costDate":"2026-12-01","tradeDocumentId":"%s"}
                """.formatted(project, document(project)));
        assertThat(linked).hasStatus(HttpStatus.CREATED);
        assertThat(linked)
                .bodyJson()
                .extractingPath("$.data.tradeDocument.tradeType")
                .isEqualTo("PURCHASE");
    }

    @Test
    void 날짜는_2000년부터이고_넣기는_중복_요청_키로_한_번만_들어간다() {
        assertThat(fixtures.post(editor, COSTS, UUID.randomUUID(), shipping("1", "0206-10-30")))
                .bodyJson()
                .extractingPath("$.data.errors[0].code")
                .isEqualTo("MIN_DATE");
        assertThat(mvc.post()
                        .uri(COSTS)
                        .cookie(editor)
                        .with(xsrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(shipping("1", "2026-12-01"))
                        .exchange())
                .hasStatus(HttpStatus.BAD_REQUEST);

        UUID key = UUID.randomUUID();
        String first = StockFixtures.read(fixtures.post(editor, COSTS, key, shipping("7", "2026-12-01")), "$.data.id");
        assertThat(fixtures.post(editor, COSTS, key, shipping("7", "2026-12-01")))
                .bodyJson()
                .extractingPath("$.data.id")
                .isEqualTo(first);
        assertThat(jdbc.sql("SELECT count(*) FROM cost.extra_costs WHERE project_id = :project AND amount = 7")
                        .param("project", project)
                        .query(Long.class)
                        .single())
                .isEqualTo(1L);
    }

    @Test
    void INV85_귀속월이_마감되면_넣기_고치기_지우기_마감된_달로_옮기기가_안_된다() {
        UUID locked = UUID.fromString(StockFixtures.read(
                fixtures.post(editor, COSTS, UUID.randomUUID(), shipping("100", "2001-05-10")), "$.data.id"));
        UUID open = UUID.fromString(StockFixtures.read(
                fixtures.post(editor, COSTS, UUID.randomUUID(), shipping("100", "2026-12-01")), "$.data.id"));
        close(CLOSED);

        assertThat(fixtures.post(editor, COSTS, UUID.randomUUID(), shipping("100", "2001-05-11")))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("PERIOD_CLOSED");
        assertThat(fixtures.get(editor, COST, locked))
                .bodyJson()
                .extractingPath("$.data.locked")
                .isEqualTo(true);
        assertThat(patch(locked, """
                        {"costType":"SHIPPING","amount":"200","costDate":"2001-05-10","version":0,"reason":"정정"}
                        """)).bodyJson().extractingPath("$.code").isEqualTo("PERIOD_CLOSED");
        assertThat(delete(locked, "{\"version\":0,\"reason\":\"정정\"}"))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("PERIOD_CLOSED");
        assertThat(patch(open, """
                        {"costType":"SHIPPING","amount":"100","costDate":"2026-12-01","attributionBasis":"MANUAL",
                         "attributionDate":"2001-05-31","version":0,"reason":"귀속 옮김"}
                        """)).bodyJson().extractingPath("$.code").isEqualTo("PERIOD_CLOSED");
    }

    private String shipping(String amount, String costDate) {
        return """
                {"projectId":"%s","costType":"SHIPPING","amount":"%s","costDate":"%s"}
                """.formatted(project, amount, costDate);
    }

    private MvcTestResult patch(UUID id, String body) {
        return mvc.patch()
                .uri(COST, id)
                .cookie(editor)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private MvcTestResult delete(UUID id, String body) {
        return mvc.delete()
                .uri(COST, id)
                .cookie(editor)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private UUID project() {
        return jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, status, created_by)
                        VALUES (:code, '부대비용 시험', 'ACTIVE', uuidv7()) RETURNING id
                        """)
                .param("code", StockFixtures.newCode("EC-"))
                .query(UUID.class)
                .single();
    }

    private UUID document(UUID projectId) {
        return jdbc.sql("""
                        INSERT INTO project.trade_documents
                            (project_id, trade_type, partner_id, document_no, document_date, status, created_by)
                        VALUES (:project, 'PURCHASE', :partner, :no, '2026-12-01', 'DRAFT', uuidv7())
                        RETURNING id
                        """)
                .param("project", projectId)
                .param("partner", partner)
                .param("no", StockFixtures.newCode("EC-"))
                .query(UUID.class)
                .single();
    }

    private UUID loan(String direction, String approval) {
        return jdbc.sql("""
                        INSERT INTO loan.loan_documents
                            (loan_no, direction, partner_id, settlement_method, approval_status, created_by)
                        VALUES (:no, :direction, :partner, 'RETURN_ORIGINAL', :approval, uuidv7()) RETURNING id
                        """)
                .param("no", StockFixtures.newCode("EC-"))
                .param("direction", direction)
                .param("partner", partner)
                .param("approval", approval)
                .query(UUID.class)
                .single();
    }

    private List<String> changes(UUID id) {
        return jdbc.sql("""
                        SELECT field_name || ':' || coalesce(old_value, 'null') || '>' || coalesce(new_value, 'null')
                        FROM cost.cost_changes WHERE target_type = 'EXTRA_COST' AND target_id = :id
                        ORDER BY changed_at, id
                        """).param("id", id).query(String.class).list();
    }

    private void close(String period) {
        jdbc.sql("INSERT INTO inventory.period_closings (period, status, closed_at) VALUES (:period, 'CLOSED', now())")
                .param("period", period)
                .update();
    }

    /** 시험용으로 켠 외화(소수 2자리). */
    private String currency(String code) {
        jdbc.sql("""
                        INSERT INTO cost.currencies (code, name, minor_unit, is_active) VALUES (:code, '시험 통화', 2, true)
                        ON CONFLICT (code) DO UPDATE SET is_active = true
                        """).param("code", code).update();
        return code;
    }
}
