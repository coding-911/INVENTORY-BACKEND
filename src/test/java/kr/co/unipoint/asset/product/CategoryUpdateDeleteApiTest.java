package kr.co.unipoint.asset.product;

import static kr.co.unipoint.asset.support.TestLogins.xsrf;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.support.TestLogins;
import kr.co.unipoint.asset.support.TestcontainersConfiguration;
import kr.co.unipoint.asset.user.domain.Permission;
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

/** 품목군 수정·삭제 (API 목록 "품목군 수정 (이름·순서·사용 여부)", "품목군 삭제", ADR-13). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CategoryUpdateDeleteApiTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    TestLogins logins;
    Cookie manager;

    @BeforeEach
    void setUp() {
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        manager = logins.loginWithPermissions("MASTER_MANAGE");
    }

    @Test
    void 보낸_항목만_바꾼다() {
        UUID id = insertCategory(newCode(), "원래 이름", 70);
        String code = newCode();

        MvcTestResult result = patch(manager, id, "{\"code\":\"" + code + "\",\"isActive\":false}");

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data.code").isEqualTo(code);
        assertThat(result).bodyJson().extractingPath("$.data.name").isEqualTo("원래 이름");
        assertThat(result).bodyJson().extractingPath("$.data.sortOrder").isEqualTo(70);
        assertThat(result).bodyJson().extractingPath("$.data.isActive").isEqualTo(false);

        MvcTestResult second = patch(manager, id, "{\"name\":\"새 이름\",\"sortOrder\":3,\"isActive\":true}");

        assertThat(second).bodyJson().extractingPath("$.data.code").isEqualTo(code);
        assertThat(second).bodyJson().extractingPath("$.data.name").isEqualTo("새 이름");
        assertThat(second).bodyJson().extractingPath("$.data.sortOrder").isEqualTo(3);
        assertThat(second).bodyJson().extractingPath("$.data.isActive").isEqualTo(true);
    }

    @Test
    void 자기_코드를_그대로_보내면_겹침이_아니다() {
        String code = newCode();
        UUID id = insertCategory(code, "그대로", 1);

        assertThat(patch(manager, id, "{\"code\":\"" + code + "\"}")).hasStatus(HttpStatus.OK);
    }

    @Test
    void 다른_품목군이나_삭제된_품목군의_코드로_바꾸면_400_CATEGORY_CODE_DUPLICATE() {
        UUID id = insertCategory(newCode(), "바꿀 것", 1);
        String deleted = newCode();
        UUID deletedId = insertCategory(deleted, "지운 것", 2);
        jdbc.sql("UPDATE product.product_categories SET deleted_at = now(), deleted_by = uuidv7() WHERE id = :id")
                .param("id", deletedId)
                .update();

        for (String code : List.of("UPS", deleted)) {
            MvcTestResult result = patch(manager, id, "{\"code\":\"" + code + "\"}");

            assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
            assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("CATEGORY_CODE_DUPLICATE");
        }
    }

    @Test
    void 빈_값이나_긴_값은_400_VALIDATION_FAILED() {
        UUID id = insertCategory(newCode(), "검사", 1);
        List<String> bodies = List.of(
                "{\"code\":\" \"}",
                "{\"name\":\"\"}",
                "{\"code\":\"" + "A".repeat(31) + "\"}",
                "{\"name\":\"" + "가".repeat(101) + "\"}");

        for (String body : bodies) {
            MvcTestResult result = patch(manager, id, body);

            assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
            assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
        }
    }

    @Test
    void sortOrder는_0부터_9999까지만_받고_거절하면_그대로다() {
        UUID id = insertCategory(newCode(), "경계", 5);

        for (int rejected : List.of(-1, 10000, Integer.MAX_VALUE)) {
            MvcTestResult result = patch(manager, id, "{\"sortOrder\":" + rejected + "}");

            assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
            assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
            assertThat(result)
                    .bodyJson()
                    .extractingPath("$.data.errors[0].field")
                    .isEqualTo("sortOrder");
        }
        assertThat(jdbc.sql("SELECT sort_order FROM product.product_categories WHERE id = :id")
                        .param("id", id)
                        .query(Integer.class)
                        .single())
                .isEqualTo(5);

        for (int allowed : List.of(9999, 0)) {
            MvcTestResult result = patch(manager, id, "{\"sortOrder\":" + allowed + "}");

            assertThat(result).hasStatus(HttpStatus.OK);
            assertThat(result).bodyJson().extractingPath("$.data.sortOrder").isEqualTo(allowed);
        }
    }

    @Test
    void 없거나_삭제된_품목군은_404() {
        UUID deletedId = insertCategory(newCode(), "지운 것", 1);
        assertThat(delete(manager, deletedId)).hasStatus(HttpStatus.OK);

        for (UUID id : List.of(UUID.randomUUID(), deletedId)) {
            assertThat(patch(manager, id, "{\"name\":\"없음\"}")).hasStatus(HttpStatus.NOT_FOUND);
            assertThat(delete(manager, id)).hasStatus(HttpStatus.NOT_FOUND);
        }
    }

    @Test
    void 제품이_없으면_지우고_목록에서_빠진다_코드는_다시_쓸_수_없다() {
        String code = newCode();
        UUID id = insertCategory(code, "지울 것", 1);

        MvcTestResult result = delete(manager, id);

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(jdbc.sql("SELECT deleted_at IS NOT NULL AND deleted_by IS NOT NULL"
                                + " FROM product.product_categories WHERE id = :id")
                        .param("id", id)
                        .query(Boolean.class)
                        .single())
                .isTrue();
        assertThat(mvc.get().uri("/api/v1/product/category/{id}", id).cookie(manager))
                .hasStatus(HttpStatus.NOT_FOUND);
        MvcTestResult again = mvc.post()
                .uri("/api/v1/product/category")
                .cookie(manager)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + code + "\",\"name\":\"다시\"}")
                .exchange();
        assertThat(again).bodyJson().extractingPath("$.code").isEqualTo("CATEGORY_CODE_DUPLICATE");
    }

    @Test
    void 그_품목군의_제품이_있으면_삭제된_제품이라도_400_CATEGORY_IN_USE() {
        UUID live = insertCategory(newCode(), "제품 있음", 1);
        UUID onlyDeleted = insertCategory(newCode(), "지운 제품만", 2);
        insertProduct(live, false);
        insertProduct(onlyDeleted, true);

        for (UUID id : List.of(live, onlyDeleted)) {
            MvcTestResult result = delete(manager, id);

            assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
            assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("CATEGORY_IN_USE");
        }
    }

    @Test
    void MASTER_MANAGE만_빠지면_다른_권한이_모두_있어도_403() {
        String[] allButMaster = Arrays.stream(Permission.values())
                .filter(p -> p != Permission.MASTER_MANAGE)
                .map(Enum::name)
                .toArray(String[]::new);
        Cookie other = logins.loginWithPermissions(allButMaster);
        UUID id = insertCategory(newCode(), "막힘", 1);

        assertThat(patch(other, id, "{\"name\":\"바꿈\"}")).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(delete(other, id)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(jdbc.sql("SELECT name FROM product.product_categories WHERE id = :id AND deleted_at IS NULL")
                        .param("id", id)
                        .query(String.class)
                        .single())
                .isEqualTo("막힘");
    }

    private MvcTestResult patch(Cookie session, UUID id, String body) {
        return mvc.patch()
                .uri("/api/v1/product/category/{id}", id)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private MvcTestResult delete(Cookie session, UUID id) {
        return mvc.delete()
                .uri("/api/v1/product/category/{id}", id)
                .cookie(session)
                .with(xsrf())
                .exchange();
    }

    private UUID insertCategory(String code, String name, int sortOrder) {
        return jdbc.sql("""
                        INSERT INTO product.product_categories (code, name, sort_order)
                        VALUES (:code, :name, :sortOrder) RETURNING id
                        """)
                .param("code", code)
                .param("name", name)
                .param("sortOrder", sortOrder)
                .query(UUID.class)
                .single();
    }

    private void insertProduct(UUID categoryId, boolean deleted) {
        jdbc.sql("""
                        INSERT INTO product.products (item_code, product_name, category_id, created_by, deleted_at, deleted_by)
                        VALUES (:itemCode, '시험 제품', :categoryId, uuidv7(),
                                CASE WHEN :deleted THEN now() END, CASE WHEN :deleted THEN uuidv7() END)
                        """)
                .param("itemCode", "T-" + UUID.randomUUID())
                .param("categoryId", categoryId)
                .param("deleted", deleted)
                .update();
    }

    private static String newCode() {
        return "C_"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    }
}
