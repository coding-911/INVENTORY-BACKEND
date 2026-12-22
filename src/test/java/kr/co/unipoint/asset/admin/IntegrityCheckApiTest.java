package kr.co.unipoint.asset.admin;

import static kr.co.unipoint.asset.support.StockFixtures.read;
import static kr.co.unipoint.asset.support.TestLogins.xsrf;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.admin.application.IntegrityCheckService;
import kr.co.unipoint.asset.support.StockFixtures;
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

/**
 * 정합성 점검 (API 목록 "정합성 점검 목록", "정합성 점검 실행", INV-78, 불변 조건 10절 C1~C16). 점검 쿼리 16개를 모두 실제 스키마에서 돌린다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class IntegrityCheckApiTest {

    static final String RUN = "/api/v1/admin/integrity-check/run";

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    IntegrityCheckService service;

    StockFixtures fixtures;
    TestLogins logins;
    Cookie auditor;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        auditor = logins.loginWithPermissions("AUDIT_VIEW");
    }

    @Test
    void INV78_현재_재고가_원장_합과_다르면_걸리고_바로잡으면_다음_점검에서_해결된다() {
        UUID product = fixtures.product(false);
        UUID location = fixtures.internalLocation();
        fixtures.open(logins.loginWithPermissions("STOCK_ADJUST"), product, location, 5, null);
        UUID before = logins.idOf(auditor);
        try {
            setBalance(product, 4);

            MvcTestResult run = run(auditor);
            assertThat(run).hasStatus(HttpStatus.OK);
            assertThat((Integer) read(run, "$.data.newCount")).isPositive();
            List<Object> found = read(
                    fixtures.get(auditor, "/api/v1/admin/integrity-check?checkCode=C1&size=100"),
                    "$.data.items[?(@.detail.productId=='%s')]".formatted(product));
            assertThat(found).hasSize(1);
            MvcTestResult list = fixtures.get(auditor, "/api/v1/admin/integrity-check?checkCode=C1&size=100");
            String item = "$.data.items[?(@.detail.productId=='%s')]".formatted(product);
            assertThat(read(list, item + ".checkName").toString()).contains("원장");
            String itemCode = jdbc.sql("SELECT item_code FROM product.products WHERE id = :id")
                    .param("id", product)
                    .query(String.class)
                    .single();
            assertThat(read(list, item + ".targetLabel").toString())
                    .contains(itemCode)
                    .contains("정상 · 자사");
            assertThat(read(list, item + ".target.type").toString()).contains("PRODUCT");
            assertThat(read(list, item + ".target.id").toString()).contains(product.toString());
            assertThat(read(list, item + ".summary").toString()).contains("현재 재고 4 · 원장 합계 5");
            assertThat(jdbc.sql("""
                            SELECT count(*) FROM admin.notifications
                            WHERE recipient_user_id = :user AND notification_type = 'INTEGRITY_ALERT'
                            """).param("user", before).query(Integer.class).single())
                    .isPositive();

            // 같은 문제는 다시 돌려도 새로 세지 않는다
            run(auditor);
            assertThat((List<Object>) read(
                            fixtures.get(auditor, "/api/v1/admin/integrity-check?checkCode=C1&size=100"),
                            "$.data.items[?(@.detail.productId=='%s')]".formatted(product)))
                    .hasSize(1);
        } finally {
            setBalance(product, 5);
        }

        MvcTestResult fixed = run(auditor);
        assertThat((Integer) read(fixed, "$.data.resolvedCount")).isPositive();
        assertThat((List<Object>) read(
                        fixtures.get(auditor, "/api/v1/admin/integrity-check?checkCode=C1&size=100"),
                        "$.data.items[?(@.detail.productId=='%s')]".formatted(product)))
                .isEmpty();
        List<Object> resolved = read(
                fixtures.get(auditor, "/api/v1/admin/integrity-check?openOnly=false&checkCode=C1&size=100"),
                "$.data.items[?(@.detail.productId=='%s')].resolvedAt".formatted(product));
        assertThat(resolved).hasSize(1).doesNotContainNull();
    }

    @Test
    void INV78_새벽_점검이_찾은_문제는_바로잡을_때까지_열려_있다() {
        UUID product = fixtures.product(false);
        fixtures.open(logins.loginWithPermissions("STOCK_ADJUST"), product, fixtures.internalLocation(), 5, null);
        try {
            setBalance(product, 4);

            service.daily();

            assertThat((List<Object>) read(
                            fixtures.get(auditor, "/api/v1/admin/integrity-check?checkCode=C1&size=100"),
                            "$.data.items[?(@.detail.productId=='%s')]".formatted(product)))
                    .hasSize(1);
        } finally {
            setBalance(product, 5);
            run(auditor);
        }
    }

    @Test
    void 대상을_찾을_수_없으면_종류와_키를_그대로_보이고_링크는_없다() {
        Map<String, String> keys = new LinkedHashMap<>();
        for (String type : List.of("EQUIPMENT", "STOCK_TRANSACTION", "TRADE_LINE", "PRODUCT", "LOAN_LINE")) {
            keys.put(type, UUID.randomUUID().toString());
        }
        keys.put("TRADE_DOCUMENT", UUID.randomUUID() + "|" + UUID.randomUUID());
        keys.put("LEDGER_PAIR", UUID.randomUUID().toString());
        List<UUID> ids = new ArrayList<>();
        try {
            keys.forEach((type, key) -> ids.add(jdbc.sql("""
                            INSERT INTO admin.integrity_check_results
                                (check_code, target_type, target_key, detail, first_found_at, last_found_at, resolved_at)
                            VALUES ('C8', :type, :key, CAST(:detail AS jsonb), now(), now(), now())
                            RETURNING id
                            """)
                    .param("type", type)
                    .param("key", key)
                    .param(
                            "detail",
                            type.equals("LEDGER_PAIR")
                                    ? "{\"transactionId\": \"%s\"}".formatted(UUID.randomUUID())
                                    : "{}")
                    .query(UUID.class)
                    .single()));

            MvcTestResult list =
                    fixtures.get(auditor, "/api/v1/admin/integrity-check?openOnly=false&checkCode=C8&size=50");
            assertThat(list).hasStatus(HttpStatus.OK);
            keys.forEach((type, key) -> {
                String item = "$.data.items[?(@.targetKey=='%s')]".formatted(key);
                assertThat(read(list, item + ".targetLabel").toString()).contains(type + " " + key);
                assertThat((List<Object>) read(list, item + ".target")).containsOnlyNulls();
            });
        } finally {
            jdbc.sql("DELETE FROM admin.integrity_check_results WHERE id IN (:ids)")
                    .param("ids", ids)
                    .update();
        }
    }

    @Test
    void 감사_조회_권한이_있어야_점검을_보고_돌린다() {
        Cookie other = logins.loginWithPermissions("STOCK_ADJUST");

        assertThat(fixtures.get(other, "/api/v1/admin/integrity-check")).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(run(other)).hasStatus(HttpStatus.FORBIDDEN);
    }

    private MvcTestResult run(Cookie session) {
        return mvc.post().uri(RUN).cookie(session).with(xsrf()).exchange();
    }

    private void setBalance(UUID product, int quantity) {
        jdbc.sql("UPDATE inventory.stock_balances SET quantity = :q WHERE product_id = :p")
                .param("q", quantity)
                .param("p", product)
                .update();
    }
}
