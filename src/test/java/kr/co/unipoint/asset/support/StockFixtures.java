package kr.co.unipoint.asset.support;

import static kr.co.unipoint.asset.support.TestLogins.xsrf;
import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 재고·장비 API 테스트용 데이터와 요청. 테스트끼리 DB를 함께 쓰므로 제품·위치·시리얼은 매번 새로 만든다. 기준일은 한 행뿐이라 {@code CutoverApiTest}가 먼저
 * 정하고, 다른 테스트는 그 날짜를 쓴다.
 */
public final class StockFixtures {

    /** 기준일을 아직 아무도 정하지 않았을 때 쓰는 날짜(오늘 − 40일). */
    public static final int CUTOVER_DAYS_AGO = 40;

    private final JdbcClient jdbc;
    private final MockMvcTester mvc;

    public StockFixtures(JdbcClient jdbc, MockMvcTester mvc) {
        this.jdbc = jdbc;
        this.mvc = mvc;
    }

    public static LocalDate today() {
        return LocalDate.now(ZoneId.of("Asia/Seoul"));
    }

    public static String newCode(String prefix) {
        return prefix
                + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    }

    /** 기준일. 정해져 있지 않으면 오늘 − 40일로 바로 넣는다. */
    public LocalDate cutover() {
        LocalDate date = jdbc.sql("SELECT cutover_date FROM inventory.cutover WHERE id = 1")
                .query(LocalDate.class)
                .optional()
                .orElse(null);
        if (date != null) {
            return date;
        }
        LocalDate value = today().minusDays(CUTOVER_DAYS_AGO);
        jdbc.sql("UPDATE inventory.cutover SET cutover_date = :date, set_at = now() WHERE id = 1")
                .param("date", value)
                .update();
        return value;
    }

    public UUID product(boolean serialManaged) {
        UUID categoryId =
                jdbc.sql("""
                        INSERT INTO product.product_categories (code, name, sort_order, is_active)
                        VALUES (:code, :code, 90, true) RETURNING id
                        """).param("code", newCode("PC_")).query(UUID.class).single();
        String code = newCode("S");
        return jdbc.sql("""
                        INSERT INTO product.products (item_code, product_name, category_id, serial_managed, created_by)
                        VALUES (:code, :name, :categoryId, :serial, uuidv7()) RETURNING id
                        """)
                .param("code", code)
                .param("name", "재고 " + code)
                .param("categoryId", categoryId)
                .param("serial", serialManaged)
                .query(UUID.class)
                .single();
    }

    /** 새 창고의 자사 창고 위치. */
    public UUID internalLocation() {
        UUID warehouseId =
                jdbc.sql("""
                        INSERT INTO warehouse.warehouses (warehouse_code, warehouse_name, created_by)
                        VALUES (:code, :code, uuidv7()) RETURNING id
                        """).param("code", newCode("W")).query(UUID.class).single();
        return jdbc.sql("""
                        INSERT INTO warehouse.locations (location_code, location_name, location_type, warehouse_id, created_by)
                        VALUES (:code, :code, 'INTERNAL', :warehouseId, uuidv7()) RETURNING id
                        """)
                .param("code", newCode("L"))
                .param("warehouseId", warehouseId)
                .query(UUID.class)
                .single();
    }

    /** 외부 위치. {@code type}은 REPAIR·LOAN_OUT·CUSTOMER_SITE. */
    public UUID externalLocation(String type) {
        return jdbc.sql("""
                        INSERT INTO warehouse.locations (location_code, location_name, location_type, partner_id, created_by)
                        VALUES (:code, :code, :type, :partnerId, uuidv7()) RETURNING id
                        """)
                .param("code", newCode("X"))
                .param("type", type)
                .param("partnerId", partner())
                .query(UUID.class)
                .single();
    }

    public UUID partner() {
        return jdbc.sql("INSERT INTO partner.partners (partner_name, created_by) VALUES (:name, uuidv7()) RETURNING id")
                .param("name", newCode("업체"))
                .query(UUID.class)
                .single();
    }

    /** 예: {@code set("warehouse.locations", id, "is_active = false")}. */
    public void set(String table, UUID id, String assignment) {
        jdbc.sql("UPDATE " + table + " SET " + assignment + " WHERE id = :id")
                .param("id", id)
                .update();
    }

    /** 새 중복 요청 키로 보낸다. */
    public MvcTestResult post(Cookie session, String uri, String body) {
        return post(session, uri, UUID.randomUUID(), body);
    }

    public MvcTestResult post(Cookie session, String uri, UUID key, String body) {
        return mvc.post()
                .uri(uri)
                .cookie(session)
                .with(xsrf())
                .header("Idempotency-Key", key.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    public MvcTestResult get(Cookie session, String uri, Object... vars) {
        return mvc.get().uri(uri, vars).cookie(session).exchange();
    }

    /** 초기 재고 한 줄. {@code serials}는 JSON 배열 글자(예: {@code [{"serialNo":"A1"}]}) 또는 null. */
    public MvcTestResult opening(
            Cookie session,
            LocalDate date,
            UUID productId,
            UUID locationId,
            String condition,
            int quantity,
            String serials) {
        return post(session, "/api/v1/inventory/opening", """
                {"businessDate":"%s","lines":[{"productId":"%s","locationId":"%s","stockCondition":"%s",
                 "quantity":%d,"serials":%s}]}
                """.formatted(
                        date, productId, locationId, condition, quantity, serials));
    }

    /** 기준일에 자사 창고 위치로 정상 재고를 넣고 처리 묶음 응답을 준다. */
    public MvcTestResult open(Cookie session, UUID productId, UUID locationId, int quantity, String serials) {
        MvcTestResult result = opening(session, cutover(), productId, locationId, "AVAILABLE", quantity, serials);
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return result;
    }

    /** 위치 옮기기 한 줄(자사 정상 재고). {@code equipmentIds}는 JSON 배열 글자 또는 null. */
    public MvcTestResult transfer(
            Cookie session, LocalDate date, UUID productId, UUID from, UUID to, int quantity, String equipmentIds) {
        return post(session, "/api/v1/inventory/transfer", """
                {"businessDate":"%s","lines":[{"productId":"%s","fromLocationId":"%s","toLocationId":"%s",
                 "stockCondition":"AVAILABLE","quantity":%d,"equipmentIds":%s}]}
                """.formatted(
                        date, productId, from, to, quantity, equipmentIds));
    }

    /** 현재 재고 수량(자사, 행이 없으면 0). */
    public int balance(UUID productId, UUID locationId, String condition) {
        return jdbc.sql("""
                        SELECT coalesce(sum(quantity), 0) FROM inventory.stock_balances
                        WHERE product_id = :p AND location_id = :l AND stock_condition = :c AND owner_type = 'OWN'
                        """)
                .param("p", productId)
                .param("l", locationId)
                .param("c", condition)
                .query(Integer.class)
                .single();
    }

    /**
     * 내보내기(CSV) 응답의 줄들. 200·{@code text/csv}·내려받기 헤더와 UTF-8 BOM을 확인하고 BOM 뒤를 CRLF로 나눈다(첫 줄이 머리 줄).
     */
    public static List<String> csvLines(MvcTestResult result) {
        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result.getResponse().getContentType()).isEqualTo("text/csv;charset=UTF-8");
        assertThat(result.getResponse().getHeader("Content-Disposition"))
                .startsWith("attachment;")
                .contains("filename*=UTF-8''");
        byte[] bytes = result.getResponse().getContentAsByteArray();
        assertThat(Arrays.copyOf(bytes, 3)).containsExactly(0xEF, 0xBB, 0xBF);
        String text = new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        assertThat(text).endsWith("\r\n");
        return List.of(text.split("\r\n"));
    }

    /** 응답 본문에서 값 하나를 읽는다. */
    public static <T> T read(MvcTestResult result, String path) {
        try {
            return JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), path);
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
