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

/** 품목군 목록 (API 목록 "품목군 목록"). */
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
        MvcTestResult result = list(null);

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(codes(result)).contains("UPS", "RPDU", "RACK", "KVM", "MONITORING_SENSOR", "TH_SENSOR", "COOLING");
        List<Integer> orders = JsonPath.read(body(result), "$.data[*].sortOrder");
        assertThat(orders).isSorted();
        assertThat(result).bodyJson().extractingPath("$.data[0].id").isNotNull();
    }

    @Test
    void isActive로_거르고_삭제된_것은_빠진다() throws Exception {
        String inactive = insert(false, false);
        String deleted = insert(true, true);

        assertThat(codes(list(null))).contains(inactive).doesNotContain(deleted);
        assertThat(codes(list("true"))).doesNotContain(inactive, deleted).contains("UPS");
        assertThat(codes(list("false"))).contains(inactive).doesNotContain("UPS", deleted);
    }

    @Test
    void 로그인하지_않으면_401() {
        assertThat(mvc.get().uri("/api/v1/product/category")).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    private String insert(boolean active, boolean deleted) {
        String code = "C_"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        jdbc.sql("""
                        INSERT INTO product.product_categories (code, name, sort_order, is_active, deleted_at, deleted_by)
                        VALUES (:code, :code, 99, :active,
                                CASE WHEN :deleted THEN now() END, CASE WHEN :deleted THEN uuidv7() END)
                        """)
                .param("code", code)
                .param("active", active)
                .param("deleted", deleted)
                .update();
        return code;
    }

    private MvcTestResult list(String isActive) {
        var request = mvc.get().uri("/api/v1/product/category").cookie(viewer);
        if (isActive != null) {
            request = request.param("isActive", isActive);
        }
        return request.exchange();
    }

    private static List<String> codes(MvcTestResult result) throws Exception {
        return JsonPath.read(body(result), "$.data[*].code");
    }

    private static String body(MvcTestResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
