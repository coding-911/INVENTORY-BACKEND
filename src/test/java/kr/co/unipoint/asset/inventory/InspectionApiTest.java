package kr.co.unipoint.asset.inventory;

import static kr.co.unipoint.asset.support.StockFixtures.newCode;
import static kr.co.unipoint.asset.support.StockFixtures.read;
import static kr.co.unipoint.asset.support.StockFixtures.today;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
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

/** 검수 판정 (API 목록 "검수 판정", 재고 원장 처리 규칙 5.2, #68, INV-03·21). {@code STOCK_OPERATE}, 중복 요청 키 필수. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class InspectionApiTest {

    private static final String INSPECTION = "/api/v1/inventory/inspection-result";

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
    UUID location;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        adjuster = logins.loginWithPermissions("STOCK_ADJUST");
        operator = logins.loginWithPermissions("STOCK_OPERATE");
        location = fixtures.internalLocation();
    }

    @Test
    void 검수_대기를_정상으로_판정하면_같은_위치에서_상태만_바뀐다() {
        UUID product = fixtures.product(false);
        open(product, "INSPECTION", 5, null);

        MvcTestResult result = judge(product, "INSPECTION", "AVAILABLE", 3, null, null);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.transactionType").isEqualTo("INSPECTION_RESULT");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].quantityDelta")
                .isEqualTo(-3);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[1].stockCondition")
                .isEqualTo("AVAILABLE");
        assertThat((String) read(result, "$.data.lines[0].pairId")).isEqualTo(read(result, "$.data.lines[1].pairId"));
        assertThat(fixtures.balance(product, location, "INSPECTION")).isEqualTo(2);
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(3);
    }

    @Test
    void 정상을_불량으로_판정할_때는_사유가_필요하다() {
        UUID product = fixtures.product(false);
        open(product, "AVAILABLE", 2, null);

        MvcTestResult noReason = judge(product, "AVAILABLE", "DEFECTIVE", 1, null, null);
        assertThat(noReason).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(noReason).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("lines[0].reason");

        MvcTestResult result = judge(product, "AVAILABLE", "DEFECTIVE", 1, null, "보관 중 고장");
        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.lines[1].note").isEqualTo("보관 중 고장");
        assertThat(fixtures.balance(product, location, "DEFECTIVE")).isEqualTo(1);
    }

    @Test
    void 불량을_정상으로_판정할_수_없다() {
        UUID product = fixtures.product(false);
        open(product, "DEFECTIVE", 1, null);

        MvcTestResult result = judge(product, "DEFECTIVE", "AVAILABLE", 1, null, "다시 봄");

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("INSPECTION_NOT_ALLOWED");
        assertThat(fixtures.balance(product, location, "DEFECTIVE")).isEqualTo(1);
    }

    @Test
    void 시리얼_장비는_장비마다_판정하고_장비_상태와_이력이_바뀐다() {
        UUID product = fixtures.product(true);
        MvcTestResult opened = open(product, "INSPECTION", 1, "[{\"serialNo\":\"%s\"}]".formatted(newCode("SN")));
        String equipmentId = read(opened, "$.data.lines[0].equipment.id");

        MvcTestResult result = judge(product, "INSPECTION", "DEFECTIVE", 1, "[\"%s\"]".formatted(equipmentId), "외관 파손");

        assertThat(result).hasStatus(HttpStatus.CREATED);
        MvcTestResult equipment = fixtures.get(operator, "/api/v1/equipment/{id}", equipmentId);
        assertThat(equipment).bodyJson().extractingPath("$.data.status").isEqualTo("DEFECTIVE");
        assertThat(equipment)
                .bodyJson()
                .extractingPath("$.data.events[1].eventType")
                .isEqualTo("INSPECTION_RESULT");
        assertThat(equipment)
                .bodyJson()
                .extractingPath("$.data.events[1].fromStatus")
                .isEqualTo("INSPECTION");
    }

    @Test
    void INV21_다른_상태의_장비는_판정할_수_없다() {
        UUID product = fixtures.product(true);
        MvcTestResult opened = open(product, "AVAILABLE", 1, "[{\"serialNo\":\"%s\"}]".formatted(newCode("SN")));
        String equipmentId = read(opened, "$.data.lines[0].equipment.id");
        open(product, "INSPECTION", 1, "[{\"serialNo\":\"%s\"}]".formatted(newCode("SN")));

        MvcTestResult result = judge(product, "INSPECTION", "AVAILABLE", 1, "[\"%s\"]".formatted(equipmentId), null);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("EQUIPMENT_STATE_INVALID");
    }

    @Test
    void INV03_검수_대기_재고보다_많이_판정할_수_없다() {
        UUID product = fixtures.product(false);
        open(product, "INSPECTION", 1, null);

        MvcTestResult result = judge(product, "INSPECTION", "AVAILABLE", 2, null, null);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("STOCK_INSUFFICIENT");
    }

    @Test
    void 재고_처리_권한이_있어야_판정한다() {
        UUID product = fixtures.product(false);
        open(product, "INSPECTION", 1, null);

        assertThat(fixtures.post(adjuster, INSPECTION, body(product, "INSPECTION", "AVAILABLE", 1, null, null)))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    private MvcTestResult open(UUID product, String condition, int quantity, String serials) {
        MvcTestResult result =
                fixtures.opening(adjuster, fixtures.cutover(), product, location, condition, quantity, serials);
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return result;
    }

    private MvcTestResult judge(
            UUID product, String from, String to, int quantity, String equipmentIds, String reason) {
        return fixtures.post(operator, INSPECTION, body(product, from, to, quantity, equipmentIds, reason));
    }

    private String body(UUID product, String from, String to, int quantity, String equipmentIds, String reason) {
        return """
                {"businessDate":"%s","lines":[{"productId":"%s","locationId":"%s","fromCondition":"%s",
                 "toCondition":"%s","quantity":%d,"equipmentIds":%s,"reason":%s}]}
                """.formatted(
                        today(),
                        product,
                        location,
                        from,
                        to,
                        quantity,
                        equipmentIds,
                        reason == null ? "null" : "\"" + reason + "\"");
    }
}
