package kr.co.unipoint.asset.product;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.support.TestLogins;
import kr.co.unipoint.asset.support.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** 품목군 목록·한 건 (API 목록 "품목군 목록"·"품목군 조회"). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CategoryReadApiTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    Cookie viewer;

    @BeforeEach
    void setUp() {
        viewer = new TestLogins(mvc, jdbc, passwordEncoder).loginAs("USER_BASIC");
    }

    @Test
    void 일반_사용자도_보고_표시_순서대로이며_처음_품목군이_들어_있다() throws Exception {
        MvcTestResult result = list(null, null, "200");

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(codes(result)).contains("UPS", "RPDU", "RACK", "KVM", "MONITORING_SENSOR", "TH_SENSOR", "COOLING");
        List<Integer> orders = JsonPath.read(body(result), "$.data.items[*].sortOrder");
        assertThat(orders).isSorted();
        assertThat(result).bodyJson().extractingPath("$.data.items[0].id").isNotNull();
        assertThat(result).bodyJson().extractingPath("$.data.page").isEqualTo(1);
    }

    @Test
    void 코드나_이름의_일부로_찾고_페이지로_나눈다() throws Exception {
        String tag = "K"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
        for (int i = 0; i < 3; i++) {
            insert(tag + "_" + i, "이름" + i, true, false);
        }
        insert("Z" + tag.substring(1), "검색어 " + tag.toLowerCase() + " 들어간 이름", true, false);

        MvcTestResult found = list(tag.toLowerCase(), null, null);
        assertThat(found).bodyJson().extractingPath("$.data.totalCount").isEqualTo(4);

        MvcTestResult second = mvc.get()
                .uri("/api/v1/product/category")
                .cookie(viewer)
                .param("keyword", tag)
                .param("size", "3")
                .param("page", "2")
                .param("sort", "code,asc")
                .exchange();
        assertThat(codes(second)).containsExactly("Z" + tag.substring(1));

        assertThat(codes(list("100%_없음", null, null))).isEmpty();
    }

    @Test
    void 한_건을_id로_보고_삭제된_것은_404() {
        String live = insert(true, false);
        String deleted = insert(true, true);

        assertThat(mvc.get().uri("/api/v1/product/category/{id}", idOf(live)).cookie(viewer))
                .bodyJson()
                .extractingPath("$.data.code")
                .isEqualTo(live);
        assertThat(mvc.get().uri("/api/v1/product/category/{id}", idOf(deleted)).cookie(viewer))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void MS8_가리키는_제품이_있으면_hasProducts가_true다() {
        ProductFixtures products = new ProductFixtures(jdbc);
        UUID empty = products.category(true);
        UUID used = products.category(true);
        products.product(ProductFixtures.newCode("MS8"), "품목군 확인", null, used);

        assertThat(mvc.get().uri("/api/v1/product/category/{id}", empty).cookie(viewer))
                .bodyJson()
                .extractingPath("$.data.hasProducts")
                .isEqualTo(false);
        assertThat(mvc.get().uri("/api/v1/product/category/{id}", used).cookie(viewer))
                .bodyJson()
                .extractingPath("$.data.hasProducts")
                .isEqualTo(true);
    }

    @Test
    void isActive로_거르고_삭제된_것은_빠진다() throws Exception {
        String inactive = insert(false, false);
        String deleted = insert(true, true);

        assertThat(codes(list(inactive, null, null))).containsExactly(inactive);
        assertThat(codes(list(deleted, null, null))).isEmpty();
        assertThat(codes(list(inactive, "true", null))).isEmpty();
        assertThat(codes(list(inactive, "false", null))).containsExactly(inactive);
        assertThat(codes(list("UPS", "false", null))).doesNotContain("UPS");
    }

    @Test
    void 로그인하지_않으면_401() {
        assertThat(mvc.get().uri("/api/v1/product/category")).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    private String insert(boolean active, boolean deleted) {
        String code = "C_"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        return insert(code, code, active, deleted);
    }

    private String insert(String code, String name, boolean active, boolean deleted) {
        jdbc.sql("""
                        INSERT INTO product.product_categories (code, name, sort_order, is_active, deleted_at, deleted_by)
                        VALUES (:code, :name, 99, :active,
                                CASE WHEN :deleted THEN now() END, CASE WHEN :deleted THEN uuidv7() END)
                        """)
                .param("code", code)
                .param("name", name)
                .param("active", active)
                .param("deleted", deleted)
                .update();
        return code;
    }

    private MvcTestResult list(String keyword, String isActive, String size) {
        var request = mvc.get().uri("/api/v1/product/category").cookie(viewer);
        if (keyword != null) {
            request = request.param("keyword", keyword);
        }
        if (isActive != null) {
            request = request.param("isActive", isActive);
        }
        if (size != null) {
            request = request.param("size", size);
        }
        return request.exchange();
    }

    private UUID idOf(String code) {
        return jdbc.sql("SELECT id FROM product.product_categories WHERE code = :code")
                .param("code", code)
                .query(UUID.class)
                .single();
    }

    private static List<String> codes(MvcTestResult result) throws Exception {
        return JsonPath.read(body(result), "$.data.items[*].code");
    }

    private static String body(MvcTestResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
