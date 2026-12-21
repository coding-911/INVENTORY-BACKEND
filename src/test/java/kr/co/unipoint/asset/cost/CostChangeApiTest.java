package kr.co.unipoint.asset.cost;

import static kr.co.unipoint.asset.support.TestLogins.xsrf;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.support.StockFixtures;
import kr.co.unipoint.asset.support.TestLogins;
import kr.co.unipoint.asset.support.TestcontainersConfiguration;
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

/** 금액 변경 이력 (API 목록 "금액 변경 이력", #91·INV-83). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CostChangeApiTest {

    private static final String CHANGES = "/api/v1/cost/change";

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Test
    void INV83_COST_VIEW만_보고_프로젝트_문서_대상으로_필터한다() {
        StockFixtures fixtures = new StockFixtures(jdbc, mvc);
        TestLogins logins = new TestLogins(mvc, jdbc, passwordEncoder);
        Cookie editor = logins.loginWithPermissions("DOCUMENT_MANAGE", "STOCK_OPERATE", "COST_VIEW", "COST_EDIT");
        Cookie noView = logins.loginWithPermissions("DOCUMENT_MANAGE", "COST_EDIT");
        UUID partner = fixtures.partner();
        String code = StockFixtures.newCode("CC-");
        UUID project = jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, status, created_by)
                        VALUES (:code, '이력 시험', 'ACTIVE', uuidv7()) RETURNING id
                        """).param("code", code).query(UUID.class).single();
        UUID document = jdbc.sql("""
                        INSERT INTO project.trade_documents
                            (project_id, trade_type, partner_id, document_no, document_date, status, created_by)
                        VALUES (:project, 'PURCHASE', :partner, :no, '2026-12-01', 'DRAFT', uuidv7()) RETURNING id
                        """)
                .param("project", project)
                .param("partner", partner)
                .param("no", code)
                .query(UUID.class)
                .single();
        UUID product = fixtures.product(false);
        UUID line = jdbc.sql("""
                        INSERT INTO project.trade_lines (document_id, line_no, product_id, quantity, route, created_by)
                        VALUES (:document, 1, :product, 1, 'WAREHOUSE', uuidv7()) RETURNING id
                        """)
                .param("document", document)
                .param("product", product)
                .query(UUID.class)
                .single();
        UUID loan = jdbc.sql("""
                        INSERT INTO loan.loan_documents
                            (loan_no, direction, partner_id, project_id, settlement_method, approval_status, created_by)
                        VALUES (:no, 'OUT', :partner, :project, 'RETURN_ORIGINAL', 'APPROVED', uuidv7()) RETURNING id
                        """)
                .param("no", code)
                .param("partner", partner)
                .param("project", project)
                .query(UUID.class)
                .single();

        assertThat(patch(editor, "/api/v1/cost/trade-document/{id}/line-price", document, """
                        {"lines":[{"tradeLineId":"%s","unitPrice":"10"}]}
                        """.formatted(line)))
                .hasStatus(HttpStatus.OK);
        assertThat(fixtures.post(
                        editor, "/api/v1/cost/extra-cost", UUID.randomUUID(), """
                        {"projectId":"%s","costType":"SHIPPING","amount":"500","costDate":"2026-12-01",
                         "tradeDocumentId":"%s"}
                        """.formatted(project, document)))
                .hasStatus(HttpStatus.CREATED);
        assertThat(patch(editor, "/api/v1/cost/loan-fee/{id}", loan, "{\"amount\":\"700\"}"))
                .hasStatus(HttpStatus.OK);

        assertThat(fixtures.get(noView, CHANGES)).hasStatus(HttpStatus.FORBIDDEN);
        MvcTestResult byProject = fixtures.get(editor, CHANGES + "?projectId=" + project + "&size=200");
        assertThat(byProject).hasStatus(HttpStatus.OK);
        List<String> types = StockFixtures.read(byProject, "$.data.items[*].targetType");
        assertThat(types).contains("LINE_PRICE", "EXTRA_COST", "LOAN_FEE");
        assertThat(types.getFirst()).isEqualTo("LOAN_FEE");
        assertThat(byProject)
                .bodyJson()
                .extractingPath("$.data.items[0].targetLabel")
                .isEqualTo(code);
        assertThat(byProject)
                .bodyJson()
                .extractingPath("$.data.items[0].link.type")
                .isEqualTo("LOAN");
        assertThat(byProject)
                .bodyJson()
                .extractingPath("$.data.items[0].changedBy.name")
                .isNotNull();

        MvcTestResult byDocument = fixtures.get(editor, CHANGES + "?tradeDocumentId=" + document + "&size=200");
        List<String> documentTypes = StockFixtures.read(byDocument, "$.data.items[*].targetType");
        assertThat(documentTypes).contains("LINE_PRICE", "EXTRA_COST").doesNotContain("LOAN_FEE");
        String productLabel = jdbc.sql("SELECT item_code || ' ' || product_name FROM product.products WHERE id = :id")
                .param("id", product)
                .query(String.class)
                .single();
        MvcTestResult lines = fixtures.get(editor, CHANGES + "?targetType=LINE_PRICE&targetId=" + line);
        assertThat(lines)
                .bodyJson()
                .extractingPath("$.data.items[0].targetLabel")
                .isEqualTo(code + " 1번 · " + productLabel);
        assertThat(lines).bodyJson().extractingPath("$.data.items[0].link.id").isEqualTo(document.toString());
        assertThat(lines)
                .bodyJson()
                .extractingPath("$.data.items[0].fields[0].field")
                .isEqualTo("unitPrice");
        assertThat(lines)
                .bodyJson()
                .extractingPath("$.data.items[0].currencyAfter")
                .isEqualTo("KRW");

        // 한 번에 바꾼 항목들은 한 건이고, 금액이 어느 통화인지 함께 준다(CO10).
        String usd = "QQA";
        jdbc.sql("""
                        INSERT INTO cost.currencies (code, name, minor_unit, is_active) VALUES (:code, '시험 통화', 2, true)
                        ON CONFLICT (code) DO UPDATE SET is_active = true
                        """).param("code", usd).update();
        assertThat(patch(editor, "/api/v1/cost/trade-document/{id}/line-price", document, """
                        {"lines":[{"tradeLineId":"%s","unitPrice":"3","currency":"%s","exchangeRate":"1400",
                         "exchangeRateDate":"2026-12-01","version":0}],"reason":"외화로 정정"}
                        """.formatted(line, usd)))
                .hasStatus(HttpStatus.OK);
        MvcTestResult grouped = fixtures.get(editor, CHANGES + "?targetType=LINE_PRICE&targetId=" + line);
        assertThat(grouped).bodyJson().extractingPath("$.data.totalCount").isEqualTo(2);
        List<String> fields = StockFixtures.read(grouped, "$.data.items[0].fields[*].field");
        assertThat(fields).contains("unitPrice", "currency", "exchangeRate", "exchangeRateDate");
        assertThat(grouped).bodyJson().extractingPath("$.data.items[0].reason").isEqualTo("외화로 정정");
        assertThat(grouped)
                .bodyJson()
                .extractingPath("$.data.items[0].currencyBefore")
                .isEqualTo("KRW");
        assertThat(grouped)
                .bodyJson()
                .extractingPath("$.data.items[0].currencyAfter")
                .isEqualTo(usd);
        assertThat(grouped)
                .bodyJson()
                .extractingPath("$.data.items[1].currencyAfter")
                .isEqualTo("KRW");
        assertThat(fixtures.get(editor, CHANGES + "?targetType=WRONG")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    private MvcTestResult patch(Cookie session, String uri, UUID id, String body) {
        return mvc.patch()
                .uri(uri, id)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }
}
