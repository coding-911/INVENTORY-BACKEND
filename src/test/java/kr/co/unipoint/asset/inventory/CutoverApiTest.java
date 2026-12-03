package kr.co.unipoint.asset.inventory;

import static kr.co.unipoint.asset.support.TestLogins.xsrf;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.util.UUID;
import kr.co.unipoint.asset.support.StockFixtures;
import kr.co.unipoint.asset.support.TestLogins;
import kr.co.unipoint.asset.support.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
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

/**
 * 기준일 조회·정하기 (API 목록 "기준일 조회", "기준일 정하기", INV-58). 기준일은 한 행뿐이고 초기 재고가 생기면 영영 잠기므로, 이 클래스를 가장 먼저 돌리고
 * (junit-platform.properties의 클래스 순서) 메서드도 순서대로 돌린다. 끝나면 기준일은 오늘 − 40일로 잠긴다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Order(1)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CutoverApiTest {

    static final LocalDate BASE = StockFixtures.today().minusDays(StockFixtures.CUTOVER_DAYS_AGO);

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    StockFixtures fixtures;
    Cookie adjuster;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        adjuster = new TestLogins(mvc, jdbc, passwordEncoder).loginWithPermissions("STOCK_ADJUST");
    }

    @Test
    @Order(1)
    void INV58_기준일을_정하기_전에는_비어_있고_초기_재고를_넣을_수_없다() {
        MvcTestResult get = fixtures.get(adjuster, "/api/v1/inventory/cutover");
        assertThat(get).hasStatus(HttpStatus.OK);
        assertThat(get).bodyJson().extractingPath("$.data.cutoverDate").isNull();
        assertThat(get).bodyJson().extractingPath("$.data.locked").isEqualTo(false);

        MvcTestResult opening = fixtures.opening(
                adjuster, BASE, fixtures.product(false), fixtures.internalLocation(), "AVAILABLE", 1, null);
        assertThat(opening).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(opening).bodyJson().extractingPath("$.code").isEqualTo("OPENING_NOT_ALLOWED");
        assertThat(opening).bodyJson().extractingPath("$.data.invariant").isEqualTo("INV-58");
    }

    @Test
    @Order(2)
    void 미래_날짜로도_정할_수_있고_정한_사람과_version이_남는다() {
        MvcTestResult future = patch(adjuster, StockFixtures.today().plusDays(10), version());
        assertThat(future).hasStatus(HttpStatus.OK);
        assertThat(future)
                .bodyJson()
                .extractingPath("$.data.cutoverDate")
                .isEqualTo(StockFixtures.today().plusDays(10).toString());
        assertThat(future).bodyJson().extractingPath("$.data.setBy.name").isEqualTo("테스트");

        MvcTestResult stale = patch(adjuster, BASE, version() - 1);
        assertThat(stale).hasStatus(HttpStatus.CONFLICT);
        assertThat(stale).bodyJson().extractingPath("$.code").isEqualTo("VERSION_CONFLICT");

        assertThat(patch(adjuster, BASE, version())).hasStatus(HttpStatus.OK);
    }

    @Test
    @Order(3)
    void 기준일은_재고_조정_권한이_있어야_정한다() {
        Cookie operator = new TestLogins(mvc, jdbc, passwordEncoder).loginWithPermissions("STOCK_OPERATE");
        assertThat(patch(operator, BASE, version())).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.get(operator, "/api/v1/inventory/cutover")).hasStatus(HttpStatus.OK);
    }

    @Test
    @Order(4)
    void INV58_마감된_달이_있으면_잠긴다() {
        UUID closing = jdbc.sql("""
                        INSERT INTO inventory.period_closings (period, status, closed_at) VALUES ('2000-01', 'CLOSED', now())
                        RETURNING id
                        """).query(UUID.class).single();
        try {
            assertThat(fixtures.get(adjuster, "/api/v1/inventory/cutover"))
                    .bodyJson()
                    .extractingPath("$.data.locked")
                    .isEqualTo(true);
            MvcTestResult locked = patch(adjuster, BASE, version());
            assertThat(locked).bodyJson().extractingPath("$.code").isEqualTo("CUTOVER_LOCKED");
            MvcTestResult opening = fixtures.opening(
                    adjuster, BASE, fixtures.product(false), fixtures.internalLocation(), "AVAILABLE", 1, null);
            assertThat(opening).bodyJson().extractingPath("$.code").isEqualTo("OPENING_NOT_ALLOWED");
        } finally {
            jdbc.sql("DELETE FROM inventory.period_closings WHERE id = :id")
                    .param("id", closing)
                    .update();
        }
    }

    @Test
    @Order(5)
    void INV58_초기_재고를_넣으면_잠겨_바꿀_수_없다() {
        assertThat(fixtures.cutover()).isEqualTo(BASE);
        fixtures.open(adjuster, fixtures.product(false), fixtures.internalLocation(), 1, null);

        assertThat(fixtures.get(adjuster, "/api/v1/inventory/cutover"))
                .bodyJson()
                .extractingPath("$.data.locked")
                .isEqualTo(true);
        MvcTestResult locked = patch(adjuster, BASE.minusDays(1), version());
        assertThat(locked).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(locked).bodyJson().extractingPath("$.code").isEqualTo("CUTOVER_LOCKED");
        assertThat(locked).bodyJson().extractingPath("$.data.invariant").isEqualTo("INV-58");
    }

    private int version() {
        return jdbc.sql("SELECT version FROM inventory.cutover WHERE id = 1")
                .query(Integer.class)
                .single();
    }

    private MvcTestResult patch(Cookie session, LocalDate date, int version) {
        return mvc.patch()
                .uri("/api/v1/inventory/cutover")
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"cutoverDate\":\"%s\",\"version\":%d}".formatted(date, version))
                .exchange();
    }
}
