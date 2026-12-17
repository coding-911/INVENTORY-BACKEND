package kr.co.unipoint.asset.product;

import static kr.co.unipoint.asset.support.TestLogins.xsrf;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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

/** 품목군 추가 (API 목록 "품목군 추가", ADR-13). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CategoryCreateApiTest {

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
    void MASTER_MANAGE가_있으면_201이고_사용_중으로_들어간다() {
        String code = newCode();

        MvcTestResult result = add(manager, body(code, "새 품목군", 50));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.id").isNotNull();
        assertThat(result).bodyJson().extractingPath("$.data.code").isEqualTo(code);
        assertThat(result).bodyJson().extractingPath("$.data.name").isEqualTo("새 품목군");
        assertThat(result).bodyJson().extractingPath("$.data.sortOrder").isEqualTo(50);
        assertThat(result).bodyJson().extractingPath("$.data.isActive").isEqualTo(true);
    }

    @Test
    void sortOrder가_없으면_맨_뒤에_들어간다() {
        int max = jdbc.sql("SELECT MAX(sort_order) FROM product.product_categories WHERE deleted_at IS NULL")
                .query(Integer.class)
                .single();

        MvcTestResult result = add(manager, "{\"code\":\"" + newCode() + "\",\"name\":\"뒤\"}");

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.sortOrder").isEqualTo(max + 1);
    }

    @Test
    void sortOrder는_0부터_9999까지만_받는다() {
        for (int allowed : List.of(0, 9999)) {
            String code = newCode();

            MvcTestResult result = add(manager, body(code, "경계", allowed));
            remove(code);

            assertThat(result).hasStatus(HttpStatus.CREATED);
            assertThat(result).bodyJson().extractingPath("$.data.sortOrder").isEqualTo(allowed);
        }

        Map<Integer, String> rejected =
                Map.of(-1, "0 이상이어야 합니다", 10000, "9999까지 넣을 수 있습니다", Integer.MAX_VALUE, "9999까지 넣을 수 있습니다");
        rejected.forEach((sortOrder, message) -> {
            String code = newCode();

            MvcTestResult result = add(manager, body(code, "범위 밖", sortOrder));

            assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
            assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
            assertThat(result)
                    .bodyJson()
                    .extractingPath("$.data.errors[0].field")
                    .isEqualTo("sortOrder");
            assertThat(result)
                    .bodyJson()
                    .extractingPath("$.data.errors[0].message")
                    .isEqualTo(message);
            assertThat(count(code)).isZero();
        });
    }

    /** 상한을 두기 전에 들어간 큰 값이 남아 있어도 막히지 않는다. */
    @Test
    void 가장_큰_순서가_상한_이상이어도_sortOrder_없이_상한으로_들어간다() {
        for (int max : List.of(9998, 9999, Integer.MAX_VALUE)) {
            String last = newCode();
            jdbc.sql("INSERT INTO product.product_categories (code, name, sort_order) VALUES (:code, '맨 뒤', :max)")
                    .param("code", last)
                    .param("max", max)
                    .update();
            String code = newCode();

            MvcTestResult result = add(manager, "{\"code\":\"" + code + "\",\"name\":\"뒤\"}");
            remove(last);
            remove(code);

            assertThat(result).hasStatus(HttpStatus.CREATED);
            assertThat(result).bodyJson().extractingPath("$.data.sortOrder").isEqualTo(9999);
        }
    }

    @Test
    void 있는_코드나_삭제된_코드와_겹치면_400_CATEGORY_CODE_DUPLICATE() {
        String deleted = newCode();
        jdbc.sql("""
                        INSERT INTO product.product_categories (code, name, sort_order, deleted_at, deleted_by)
                        VALUES (:code, :code, 99, now(), uuidv7())
                        """).param("code", deleted).update();

        for (String code : List.of("UPS", deleted)) {
            MvcTestResult result = add(manager, body(code, "겹침", 1));

            assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
            assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("CATEGORY_CODE_DUPLICATE");
        }
        assertThat(count("UPS")).isEqualTo(1);
        assertThat(count(deleted)).isEqualTo(1);
    }

    @Test
    void 같은_코드를_동시에_추가하면_하나만_201이고_나머지는_CATEGORY_CODE_DUPLICATE() throws Exception {
        String code = newCode();
        int threads = 4;
        CountDownLatch start = new CountDownLatch(1);
        Callable<Integer> task = () -> {
            start.await();
            return add(manager, body(code, "동시", 1)).getResponse().getStatus();
        };
        List<Integer> statuses = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(task));
            }
            start.countDown();
            for (Future<Integer> future : futures) {
                statuses.add(future.get());
            }
        }

        assertThat(statuses).filteredOn(status -> status == 201).hasSize(1);
        assertThat(statuses).filteredOn(status -> status == 400).hasSize(threads - 1);
        assertThat(count(code)).isEqualTo(1);
    }

    @Test
    void 입력이_틀리면_400_VALIDATION_FAILED() {
        List<String> bodies = List.of(
                "{}",
                "{\"code\":\" \",\"name\":\"가\"}",
                "{\"code\":\"" + "A".repeat(31) + "\",\"name\":\"가\"}",
                "{\"code\":\"" + newCode() + "\",\"name\":\"" + "가".repeat(101) + "\"}");

        for (String body : bodies) {
            MvcTestResult result = add(manager, body);

            assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
            assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
        }
    }

    @Test
    void MASTER_MANAGE만_빠지면_다른_권한이_모두_있어도_403() {
        String[] allButMaster = Arrays.stream(Permission.values())
                .filter(p -> p != Permission.MASTER_MANAGE)
                .map(Enum::name)
                .toArray(String[]::new);
        String code = newCode();

        MvcTestResult result = add(logins.loginWithPermissions(allButMaster), body(code, "막힘", 1));

        assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("FORBIDDEN");
        assertThat(count(code)).isZero();
    }

    private MvcTestResult add(Cookie session, String body) {
        return mvc.post()
                .uri("/api/v1/product/category")
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    /** 테스트끼리 DB를 같이 쓰므로 맨 뒤 순서에 영향을 주는 품목군은 지운다. */
    private void remove(String code) {
        jdbc.sql("UPDATE product.product_categories SET deleted_at = now(), deleted_by = uuidv7() WHERE code = :code")
                .param("code", code)
                .update();
    }

    private int count(String code) {
        return jdbc.sql("SELECT count(*) FROM product.product_categories WHERE code = :code")
                .param("code", code)
                .query(Integer.class)
                .single();
    }

    private static String body(String code, String name, int sortOrder) {
        return "{\"code\":\"" + code + "\",\"name\":\"" + name + "\",\"sortOrder\":" + sortOrder + "}";
    }

    private static String newCode() {
        return "C_"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    }
}
