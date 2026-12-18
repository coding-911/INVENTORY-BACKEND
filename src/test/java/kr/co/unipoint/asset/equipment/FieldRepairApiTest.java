package kr.co.unipoint.asset.equipment;

import static kr.co.unipoint.asset.support.StockFixtures.newCode;
import static kr.co.unipoint.asset.support.StockFixtures.read;
import static kr.co.unipoint.asset.support.StockFixtures.today;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** 현장 수리 기록 (API 목록 "현장 수리 기록", 재고 원장 처리 규칙 5.7). {@code STOCK_OPERATE}, 중복 요청 키 없음. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class FieldRepairApiTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    StockFixtures fixtures;
    TestLogins logins;
    Cookie adjuster;
    Cookie operator;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        adjuster = logins.loginWithPermissions("STOCK_ADJUST");
        operator = logins.loginWithPermissions("STOCK_OPERATE");
        fixtures.cutover();
    }

    @Test
    void 납품된_장비에_현장_수리_이력만_남고_상태와_마지막_처리일은_그대로다() {
        String equipment = delivered();

        MvcTestResult result = fieldRepair(operator, equipment, today(), "팬 교체");

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.eventType").isEqualTo("FIELD_REPAIR");
        assertThat(result).bodyJson().extractingPath("$.data.note").isEqualTo("팬 교체");
        assertThat(result).bodyJson().extractingPath("$.data.ledgerEntryId").isNull();
        assertThat(result).bodyJson().extractingPath("$.data.transaction").isNull();
        MvcTestResult detail = fixtures.get(operator, "/api/v1/equipment/{id}", equipment);
        assertThat(detail).bodyJson().extractingPath("$.data.status").isEqualTo("DELIVERED");
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.lastEventDate")
                .isEqualTo(fixtures.cutover().minusDays(1).toString());
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.events[1].eventType")
                .isEqualTo("FIELD_REPAIR");
    }

    @Test
    void 재고에_있는_장비는_현장_수리를_기록할_수_없다() {
        UUID product = fixtures.product(true);
        MvcTestResult opened = fixtures.opening(
                adjuster,
                fixtures.cutover(),
                product,
                fixtures.internalLocation(),
                "AVAILABLE",
                1,
                "[{\"serialNo\":\"%s\"}]".formatted(newCode("SN")));
        String equipment = read(opened, "$.data.lines[0].equipment.id");

        MvcTestResult result = fieldRepair(operator, equipment, today(), "점검");

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("EQUIPMENT_STATE_INVALID");
    }

    @Test
    void 마지막_처리일보다_앞선_날짜는_막는다() {
        String equipment = delivered();
        Cookie corrector = logins.loginWithPermissions("STOCK_OPERATE", "RECORD_CORRECT");

        MvcTestResult result =
                fieldRepair(corrector, equipment, fixtures.cutover().minusDays(2), "점검");

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("EQUIPMENT_DATE_ORDER");
    }

    @Test
    void 내용이_없거나_권한이_없으면_막는다() {
        String equipment = delivered();

        assertThat(fieldRepair(operator, equipment, today(), " ")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(fieldRepair(logins.loginWithPermissions("AUDIT_VIEW"), equipment, today(), "점검"))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fieldRepair(operator, UUID.randomUUID().toString(), today(), "점검"))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    /** 기준일 전날 납품한 장비(기준일 이전 납품 등록). */
    private String delivered() {
        UUID project =
                jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, created_by)
                        VALUES (:code, '현장', uuidv7()) RETURNING id
                        """).param("code", newCode("F-")).query(UUID.class).single();
        MvcTestResult result = fixtures.post(adjuster, "/api/v1/equipment/pre-cutover-delivery", """
                {"items":[{"productId":"%s","serialNo":"%s","deliveredPartnerId":"%s","projectId":"%s",
                 "deliveredDate":"%s"}]}
                """.formatted(
                        fixtures.product(true),
                        newCode("SN"),
                        fixtures.partner(),
                        project,
                        fixtures.cutover().minusDays(1)));
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return read(result, "$.data[0].id");
    }

    private MvcTestResult fieldRepair(Cookie session, String equipment, LocalDate date, String note) {
        return fixtures.post(
                session,
                "/api/v1/equipment/%s/field-repair".formatted(equipment),
                "{\"businessDate\":\"%s\",\"note\":\"%s\"}".formatted(date, note));
    }
}
