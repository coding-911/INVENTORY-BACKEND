package kr.co.unipoint.asset.dashboard;

import static kr.co.unipoint.asset.support.StockFixtures.newCode;
import static kr.co.unipoint.asset.support.StockFixtures.read;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** 홈 화면 집계 (API 목록 "홈 화면 집계", #76·#96). 다른 테스트의 데이터와 섞이므로 프로젝트 수는 늘어난 만큼, 품목군은 새로 만든 것만 본다. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DashboardApiTest {

    private static final String HOME = "/api/v1/dashboard/home";

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    StockFixtures fixtures;
    Cookie adjuster;
    Cookie viewer;

    /** SQL로 바로 넣은 재고·배정 행. 원장·배정 이력과 맞지 않아 정합성 점검(마감 테스트)을 막으므로 테스트가 끝나면 지운다. */
    final List<UUID> balances = new ArrayList<>();

    final List<UUID> allocations = new ArrayList<>();

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        TestLogins logins = new TestLogins(mvc, jdbc, passwordEncoder);
        adjuster = logins.loginWithPermissions("STOCK_ADJUST");
        viewer = logins.loginWithPermissions();
        fixtures.cutover();
    }

    @AfterEach
    void cleanUp() {
        allocations.forEach(id -> jdbc.sql("DELETE FROM allocation.allocations WHERE id = :id")
                .param("id", id)
                .update());
        balances.forEach(id -> jdbc.sql("DELETE FROM inventory.stock_balances WHERE id = :id")
                .param("id", id)
                .update());
    }

    @Test
    void 진행_중_프로젝트를_문서_구분마다_세고_두_구분이_다_있으면_두_곳에_센다() {
        long[] before = counts();
        UUID both = project("ACTIVE");
        document(both, "PURCHASE", "CONFIRMED", false);
        document(both, "SALES", "DRAFT", false);
        UUID preOrder = project("ACTIVE");
        document(preOrder, "PRE_ORDER", "CONFIRMED", false);
        document(preOrder, "PRE_ORDER", "DRAFT", false);
        document(project("ACTIVE"), "PURCHASE", "CANCELLED", false);
        document(project("ACTIVE"), "SALES", "CONFIRMED", true);
        document(project("COMPLETED"), "PURCHASE", "COMPLETED", false);
        document(project("CANCELLED"), "SALES", "CONFIRMED", false);
        project("ACTIVE");

        long[] after = counts();

        assertThat(after[0] - before[0]).isEqualTo(1);
        assertThat(after[1] - before[1]).isEqualTo(1);
        assertThat(after[2] - before[2]).isEqualTo(1);
    }

    @Test
    void 품목군_카드는_자사_창고_재고_전체와_배정_가능_수량을_보인다() {
        UUID product = fixtures.product(false);
        UUID category = categoryOf(product);
        UUID location = fixtures.internalLocation();
        fixtures.open(adjuster, product, location, 5, null);
        assertThat(fixtures.opening(adjuster, fixtures.cutover(), product, location, "INSPECTION", 2, null))
                .hasStatus(HttpStatus.CREATED);
        balance(product, fixtures.externalLocation("REPAIR"), "IN_REPAIR", 4);
        allocate(product, 3);
        UUID overAllocated = fixtures.product(false);
        fixtures.set("product.products", overAllocated, "category_id = '" + category + "'");
        fixtures.open(adjuster, overAllocated, location, 1, null);
        allocate(overAllocated, 2);
        UUID unused = categoryOf(fixtures.product(false));
        fixtures.set("product.product_categories", unused, "is_active = false");

        MvcTestResult result = fixtures.get(viewer, HOME);

        assertThat(result).hasStatus(HttpStatus.OK);
        Map<String, Object> card = card(result, category);
        assertThat(card).isNotNull();
        assertThat(((Number) card.get("warehouseQuantity")).longValue()).isEqualTo(8);
        assertThat(((Number) card.get("availableQuantity")).longValue()).isEqualTo(2);
        assertThat(card(result, unused)).isNull();
    }

    @Test
    void 사용_중지한_품목군도_창고_재고가_남았으면_보인다() {
        UUID product = fixtures.product(false);
        UUID category = categoryOf(product);
        fixtures.open(adjuster, product, fixtures.internalLocation(), 1, null);
        fixtures.set("product.product_categories", category, "is_active = false");

        Map<String, Object> card = card(fixtures.get(viewer, HOME), category);

        assertThat(card).isNotNull();
        assertThat(((Number) card.get("warehouseQuantity")).longValue()).isEqualTo(1);
    }

    @Test
    void 로그인하지_않으면_401() {
        assertThat(mvc.get().uri(HOME).exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    private long[] counts() {
        MvcTestResult result = fixtures.get(viewer, HOME);
        assertThat(result).hasStatus(HttpStatus.OK);
        return new long[] {
            ((Number) read(result, "$.data.projectCounts.purchase")).longValue(),
            ((Number) read(result, "$.data.projectCounts.sales")).longValue(),
            ((Number) read(result, "$.data.projectCounts.preOrder")).longValue()
        };
    }

    private Map<String, Object> card(MvcTestResult result, UUID category) {
        List<Map<String, Object>> cards = read(result, "$.data.categories[?(@.category.id == '" + category + "')]");
        return cards.isEmpty() ? null : cards.getFirst();
    }

    private UUID project(String status) {
        String code = newCode("P-T-");
        return jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, status, created_by)
                        VALUES (:code, :code, :status, uuidv7()) RETURNING id
                        """)
                .param("code", code)
                .param("status", status)
                .query(UUID.class)
                .single();
    }

    private void document(UUID project, String tradeType, String status, boolean deleted) {
        jdbc.sql("""
                        INSERT INTO project.trade_documents
                            (project_id, trade_type, partner_id, document_date, status, created_by, deleted_at)
                        VALUES (:project, :type, :partner, current_date, :status, uuidv7(),
                                CASE WHEN :deleted THEN now() END)
                        """)
                .param("project", project)
                .param("type", tradeType)
                .param("partner", fixtures.partner())
                .param("status", status)
                .param("deleted", deleted)
                .update();
    }

    private UUID categoryOf(UUID product) {
        return jdbc.sql("SELECT category_id FROM product.products WHERE id = :id")
                .param("id", product)
                .query(UUID.class)
                .single();
    }

    private void balance(UUID product, UUID location, String condition, int quantity) {
        balances.add(jdbc.sql("""
                        INSERT INTO inventory.stock_balances (product_id, location_id, stock_condition, owner_type, quantity)
                        VALUES (:product, :location, :condition, 'OWN', :quantity) RETURNING id
                        """)
                .param("product", product)
                .param("location", location)
                .param("condition", condition)
                .param("quantity", quantity)
                .query(UUID.class)
                .single());
    }

    private void allocate(UUID product, int quantity) {
        allocations.add(jdbc.sql("""
                        INSERT INTO allocation.allocations
                            (product_id, quantity, target_type, project_id, source_type, owner_type, created_by)
                        VALUES (:product, :quantity, 'PROJECT', :project, 'STOCK', 'OWN', uuidv7()) RETURNING id
                        """)
                .param("product", product)
                .param("quantity", quantity)
                .param("project", project("ACTIVE"))
                .query(UUID.class)
                .single());
    }
}
