package kr.co.unipoint.asset.warehouse;

import static kr.co.unipoint.asset.support.TestLogins.xsrf;

import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** 창고·위치 API 테스트용 데이터와 요청. 테스트끼리 DB를 함께 쓰므로 코드는 매번 새로 만든다. */
final class WarehouseFixtures {

    private final JdbcClient jdbc;
    private final MockMvcTester mvc;

    WarehouseFixtures(JdbcClient jdbc, MockMvcTester mvc) {
        this.jdbc = jdbc;
        this.mvc = mvc;
    }

    /** 30자 안의 새 코드. */
    static String newCode(String prefix) {
        return prefix
                + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    }

    UUID warehouse(String code, String name) {
        return jdbc.sql("""
                        INSERT INTO warehouse.warehouses (warehouse_code, warehouse_name, created_by)
                        VALUES (:code, :name, uuidv7()) RETURNING id
                        """)
                .param("code", code)
                .param("name", name)
                .query(UUID.class)
                .single();
    }

    UUID internalLocation(UUID warehouseId, String code, String name) {
        return jdbc.sql("""
                        INSERT INTO warehouse.locations (location_code, location_name, location_type, warehouse_id, created_by)
                        VALUES (:code, :name, 'INTERNAL', :warehouseId, uuidv7()) RETURNING id
                        """)
                .param("code", code)
                .param("name", name)
                .param("warehouseId", warehouseId)
                .query(UUID.class)
                .single();
    }

    UUID externalLocation(String type, UUID partnerId, String code, String name) {
        return jdbc.sql("""
                        INSERT INTO warehouse.locations (location_code, location_name, location_type, partner_id, created_by)
                        VALUES (:code, :name, :type, :partnerId, uuidv7()) RETURNING id
                        """)
                .param("code", code)
                .param("name", name)
                .param("type", type)
                .param("partnerId", partnerId)
                .query(UUID.class)
                .single();
    }

    UUID partner(String name) {
        return jdbc.sql("""
                        INSERT INTO partner.partners (partner_name, created_by)
                        VALUES (:name, uuidv7()) RETURNING id
                        """).param("name", name).query(UUID.class).single();
    }

    /** 예: {@code set("warehouse.warehouses", id, "is_active = false")}. */
    void set(String table, UUID id, String assignment) {
        jdbc.sql("UPDATE " + table + " SET " + assignment + " WHERE id = :id")
                .param("id", id)
                .update();
    }

    MvcTestResult get(Cookie session, String uri, Object... vars) {
        return mvc.get().uri(uri, vars).cookie(session).exchange();
    }

    MvcTestResult post(Cookie session, String uri, String body) {
        return mvc.post()
                .uri(uri)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    MvcTestResult patch(Cookie session, String uri, UUID id, String body) {
        return mvc.patch()
                .uri(uri, id)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    MvcTestResult delete(Cookie session, String uri, UUID id, int version) {
        return mvc.delete()
                .uri(uri, id)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":" + version + "}")
                .exchange();
    }
}
