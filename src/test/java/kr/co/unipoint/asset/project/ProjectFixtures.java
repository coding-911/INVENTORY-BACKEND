package kr.co.unipoint.asset.project;

import static kr.co.unipoint.asset.support.TestLogins.xsrf;

import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** 프로젝트·거래 문서 API 테스트용 데이터와 요청. 테스트끼리 DB를 함께 쓰므로 이름·번호는 매번 새로 만든다. */
final class ProjectFixtures {

    private final MockMvcTester mvc;
    private final JdbcClient jdbc;

    ProjectFixtures(MockMvcTester mvc, JdbcClient jdbc) {
        this.mvc = mvc;
        this.jdbc = jdbc;
    }

    static String newTag(String prefix) {
        return prefix
                + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    }

    UUID partner(boolean active) {
        return jdbc.sql("""
                        INSERT INTO partner.partners (partner_name, is_active, created_by)
                        VALUES (:name, :active, uuidv7()) RETURNING id
                        """)
                .param("name", newTag("거래처_"))
                .param("active", active)
                .query(UUID.class)
                .single();
    }

    UUID product(boolean active) {
        UUID categoryId =
                jdbc.sql("""
                        INSERT INTO product.product_categories (code, name, sort_order)
                        VALUES (:code, :code, 90) RETURNING id
                        """).param("code", newTag("PC_")).query(UUID.class).single();
        return jdbc.sql("""
                        INSERT INTO product.products (item_code, product_name, category_id, is_active, created_by)
                        VALUES (:code, '시험 제품', :categoryId, :active, uuidv7()) RETURNING id
                        """)
                .param("code", newTag("I_"))
                .param("categoryId", categoryId)
                .param("active", active)
                .query(UUID.class)
                .single();
    }

    UUID project(String status) {
        return jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, status, created_by)
                        VALUES (:code, '시험 프로젝트', :status, uuidv7()) RETURNING id
                        """)
                .param("code", newTag("T-"))
                .param("status", status)
                .query(UUID.class)
                .single();
    }

    UUID stockProject() {
        return jdbc.sql("SELECT id FROM project.projects WHERE project_code = 'STOCK'")
                .query(UUID.class)
                .single();
    }

    UUID document(UUID projectId, UUID partnerId, String status, String documentNo) {
        return document(projectId, "PURCHASE", partnerId, status, documentNo);
    }

    UUID document(UUID projectId, String tradeType, UUID partnerId, String status, String documentNo) {
        return jdbc.sql("""
                        INSERT INTO project.trade_documents
                            (project_id, trade_type, partner_id, document_no, document_date, status, created_by)
                        VALUES (:projectId, :tradeType, :partnerId, :documentNo, DATE '2026-11-01', :status, uuidv7())
                        RETURNING id
                        """)
                .param("projectId", projectId)
                .param("tradeType", tradeType)
                .param("partnerId", partnerId)
                .param("documentNo", documentNo)
                .param("status", status)
                .query(UUID.class)
                .single();
    }

    UUID line(UUID documentId, int lineNo, UUID productId, int quantity) {
        return jdbc.sql("""
                        INSERT INTO project.trade_lines (document_id, line_no, product_id, quantity, route, created_by)
                        VALUES (:documentId, :lineNo, :productId, :quantity, 'WAREHOUSE', uuidv7()) RETURNING id
                        """)
                .param("documentId", documentId)
                .param("lineNo", lineNo)
                .param("productId", productId)
                .param("quantity", quantity)
                .query(UUID.class)
                .single();
    }

    void set(String table, UUID id, String assignment) {
        jdbc.sql("UPDATE project." + table + " SET " + assignment + " WHERE id = :id")
                .param("id", id)
                .update();
    }

    int version(String table, UUID id) {
        return jdbc.sql("SELECT version FROM project." + table + " WHERE id = :id")
                .param("id", id)
                .query(Integer.class)
                .single();
    }

    MvcTestResult get(Cookie session, String uri, Object... vars) {
        return mvc.get().uri(uri, vars).cookie(session).exchange();
    }

    MvcTestResult post(Cookie session, String uri, String body, Object... vars) {
        return mvc.post()
                .uri(uri, vars)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    MvcTestResult postWithKey(Cookie session, String uri, UUID key, String body, Object... vars) {
        return mvc.post()
                .uri(uri, vars)
                .cookie(session)
                .with(xsrf())
                .header("Idempotency-Key", key.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    MvcTestResult patch(Cookie session, String uri, String body, Object... vars) {
        return mvc.patch()
                .uri(uri, vars)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    MvcTestResult delete(Cookie session, String uri, int version, Object... vars) {
        return mvc.delete()
                .uri(uri, vars)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":" + version + "}")
                .exchange();
    }
}
