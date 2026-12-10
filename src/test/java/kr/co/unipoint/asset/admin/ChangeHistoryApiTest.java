package kr.co.unipoint.asset.admin;

import static kr.co.unipoint.asset.support.StockFixtures.read;
import static kr.co.unipoint.asset.support.TestLogins.xsrf;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** 변경 이력 조회 (통합) (API 목록 "변경 이력 조회 (통합)", INV-53, 가이드 O4). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ChangeHistoryApiTest {

    private static final String HISTORY = "/api/v1/admin/change-history";
    private static final String LOAN = "/api/v1/loan";

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    StockFixtures fixtures;
    TestLogins logins;
    Cookie auditor;
    Cookie operator;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        auditor = logins.loginWithPermissions("AUDIT_VIEW");
        operator = logins.loginWithPermissions("STOCK_OPERATE", "STOCK_ADJUST");
        fixtures.cutover();
    }

    @Test
    void AUDIT_VIEW가_없으면_볼_수_없다() {
        assertThat(fixtures.get(operator, HISTORY)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.get(auditor, HISTORY)).hasStatus(HttpStatus.OK);
    }

    @Test
    void INV53_대차_품목의_제품_변경은_품목_번호와_제품_이름으로_보인다() {
        UUID partner = fixtures.partner();
        UUID before = fixtures.product(false);
        UUID after = fixtures.product(false);
        MvcTestResult created = fixtures.post(operator, LOAN, """
                {"direction":"IN","partnerId":"%s","settlementMethod":"IN_KIND","lines":[{"productId":"%s","quantity":1}]}
                """.formatted(partner, before));
        assertThat(created).hasStatus(HttpStatus.CREATED);
        UUID loan = UUID.fromString(read(created, "$.data.id"));
        String line = read(created, "$.data.lines[0].id");
        String loanNo = read(created, "$.data.loanNo");
        int version = StockFixtures.<Integer>read(created, "$.data.version");
        assertThat(mvc.patch()
                        .uri(LOAN + "/{id}", loan)
                        .cookie(operator)
                        .with(xsrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"partnerId":"%s","lines":[{"id":"%s","productId":"%s","quantity":1}],"version":%d}
                                """.formatted(partner, line, after, version)))
                .hasStatus(HttpStatus.OK);

        MvcTestResult result = fixtures.get(auditor, HISTORY + "?targetId={id}", loan);
        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(StockFixtures.<Integer>read(result, "$.data.totalCount")).isEqualTo(1);
        Map<String, Object> item = read(result, "$.data.items[0]");
        assertThat(item)
                .containsEntry("targetType", "LOAN")
                .containsEntry("targetId", loan.toString())
                .containsEntry("targetLabel", loanNo)
                .containsEntry("lineNo", 1)
                .containsEntry("field", "productId")
                .containsEntry("oldValue", label(before))
                .containsEntry("newValue", label(after));
        assertThat(StockFixtures.<String>read(result, "$.data.items[0].changedBy.id"))
                .isEqualTo(logins.idOf(operator).toString());

        // 대차 번호로도 찾고, 다른 대상만 고르면 나오지 않는다.
        assertThat(StockFixtures.<Integer>read(
                        fixtures.get(auditor, HISTORY + "?keyword={no}&targetType=LOAN", loanNo), "$.data.totalCount"))
                .isEqualTo(1);
        assertThat(StockFixtures.<Integer>read(
                        fixtures.get(auditor, HISTORY + "?targetId={id}&targetType=PRODUCT&targetType=PERIOD", loan),
                        "$.data.totalCount"))
                .isEqualTo(0);
    }

    @Test
    void 장비는_재고_처리_이력은_빼고_메모_변경만_보이고_바꾼_날로_찾는다() {
        UUID product = fixtures.product(true);
        String serialNo = StockFixtures.newCode("CH");
        fixtures.open(operator, product, fixtures.internalLocation(), 1, "[{\"serialNo\":\"%s\"}]".formatted(serialNo));
        UUID equipment = jdbc.sql("SELECT id FROM equipment.equipment WHERE serial_no = :no")
                .param("no", serialNo)
                .query(UUID.class)
                .single();
        int version = StockFixtures.<Integer>read(
                fixtures.get(operator, "/api/v1/equipment/{id}", equipment), "$.data.version");
        assertThat(mvc.patch()
                        .uri("/api/v1/equipment/{id}", equipment)
                        .cookie(operator)
                        .with(xsrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"랙 2번\",\"version\":%d}".formatted(version)))
                .hasStatus(HttpStatus.OK);

        MvcTestResult result = fixtures.get(auditor, HISTORY + "?targetType=EQUIPMENT&targetId={id}", equipment);
        List<Map<String, Object>> items = read(result, "$.data.items");
        assertThat(items)
                .singleElement()
                .satisfies(item -> assertThat(item)
                        .containsEntry("field", "NOTE_CHANGED")
                        .containsEntry("newValue", "랙 2번")
                        .containsEntry("targetLabel", label(product) + " · 시리얼 " + serialNo));

        LocalDate today = LocalDate.now(ZoneId.of("Asia/Seoul"));
        String byDate = HISTORY + "?targetId={id}&changedFrom={from}&changedTo={to}";
        assertThat(StockFixtures.<Integer>read(
                        fixtures.get(auditor, byDate, equipment, today, today), "$.data.totalCount"))
                .isEqualTo(1);
        assertThat(StockFixtures.<Integer>read(
                        fixtures.get(auditor, byDate, equipment, today.minusDays(3), today.minusDays(1)),
                        "$.data.totalCount"))
                .isEqualTo(0);
        assertThat(StockFixtures.<Integer>read(
                        fixtures.get(
                                auditor, HISTORY + "?targetId={id}&changedBy={by}", equipment, logins.idOf(auditor)),
                        "$.data.totalCount"))
                .isEqualTo(0);
    }

    private String label(UUID product) {
        return jdbc.sql("SELECT item_code || ' ' || product_name FROM product.products WHERE id = :id")
                .param("id", product)
                .query(String.class)
                .single();
    }
}
