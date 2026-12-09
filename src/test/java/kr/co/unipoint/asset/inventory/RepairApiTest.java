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

/** 수리 보내기·받기 (API 목록 "수리 보내기", "수리 받기 (다른 시리얼 포함)", 재고 원장 처리 규칙 5.4). {@code STOCK_OPERATE}, 중복 요청 키 필수. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RepairApiTest {

    private static final String OUT = "/api/v1/inventory/repair-out";
    private static final String IN = "/api/v1/inventory/repair-in";

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    StockFixtures fixtures;
    Cookie adjuster;
    Cookie operator;
    UUID warehouse;
    UUID repair;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        TestLogins logins = new TestLogins(mvc, jdbc, passwordEncoder);
        adjuster = logins.loginWithPermissions("STOCK_ADJUST");
        operator = logins.loginWithPermissions("STOCK_OPERATE");
        fixtures.cutover();
        warehouse = fixtures.internalLocation();
        repair = fixtures.externalLocation("REPAIR");
    }

    @Test
    void 수리_보내기는_창고에서_수리처로_수리_중_짝_줄을_만든다() {
        UUID product = fixtures.product(false);
        open(product, "AVAILABLE", 3, null);

        MvcTestResult result = repairOut(product, "AVAILABLE", 2, null);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.transactionType").isEqualTo("REPAIR_OUT");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[1].stockCondition")
                .isEqualTo("IN_REPAIR");
        assertThat((String) read(result, "$.data.lines[0].pairId")).isEqualTo(read(result, "$.data.lines[1].pairId"));
        assertThat(fixtures.balance(product, warehouse, "AVAILABLE")).isEqualTo(1);
        assertThat(fixtures.balance(product, repair, "IN_REPAIR")).isEqualTo(2);
    }

    @Test
    void 불량_장비를_보내면_수리처에서_수리_중이_된다() {
        UUID product = fixtures.product(true);
        String equipment = read(open(product, "DEFECTIVE", 1, serials(1)), "$.data.lines[0].equipment.id");

        assertThat(repairOut(product, "DEFECTIVE", 1, "[\"%s\"]".formatted(equipment)))
                .hasStatus(HttpStatus.CREATED);

        MvcTestResult detail = fixtures.get(operator, "/api/v1/equipment/{id}", equipment);
        assertThat(detail).bodyJson().extractingPath("$.data.status").isEqualTo("IN_REPAIR");
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.currentLocation.id")
                .isEqualTo(repair.toString());
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.events[1].eventType")
                .isEqualTo("REPAIR_OUT");
    }

    @Test
    void 검수_대기는_보낼_수_없고_수리처가_아닌_위치로_보낼_수_없다() {
        UUID product = fixtures.product(false);
        open(product, "INSPECTION", 1, null);
        open(product, "AVAILABLE", 1, null);

        MvcTestResult inspection = repairOut(product, "INSPECTION", 1, null);
        assertThat(inspection).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(inspection)
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("lines[0].stockCondition");

        repair = fixtures.externalLocation("LOAN_OUT");
        MvcTestResult notRepair = repairOut(product, "AVAILABLE", 1, null);
        assertThat(notRepair).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(notRepair).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("NOT_REPAIR");
    }

    @Test
    void 같은_장비로_받으면_창고에_검수_대기로_들어오고_원래_처리를_출처로_남긴다() {
        UUID product = fixtures.product(true);
        String equipment = read(open(product, "DEFECTIVE", 1, serials(1)), "$.data.lines[0].equipment.id");
        MvcTestResult sent = repairOut(product, "DEFECTIVE", 1, "[\"%s\"]".formatted(equipment));
        String sentId = read(sent, "$.data.id");

        MvcTestResult result =
                repairIn(product, 1, "\"%s\"".formatted(sentId), "[{\"equipmentId\":\"%s\"}]".formatted(equipment));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.transactionType").isEqualTo("REPAIR_IN");
        assertThat(result).bodyJson().extractingPath("$.data.source.type").isEqualTo("STOCK_TRANSACTION");
        assertThat(result).bodyJson().extractingPath("$.data.source.id").isEqualTo(sentId);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.referenceNo")
                .isEqualTo(read(sent, "$.data.transactionNo"));
        assertThat(fixtures.balance(product, repair, "IN_REPAIR")).isZero();
        assertThat(fixtures.balance(product, warehouse, "INSPECTION")).isEqualTo(1);
        MvcTestResult detail = fixtures.get(operator, "/api/v1/equipment/{id}", equipment);
        assertThat(detail).bodyJson().extractingPath("$.data.status").isEqualTo("INSPECTION");
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.currentLocation.id")
                .isEqualTo(warehouse.toString());
    }

    @Test
    void 다른_시리얼로_받으면_새_장비가_들어오고_원래_장비는_교체됨으로_끝나_보증을_승계한다() {
        UUID product = fixtures.product(true);
        String original = read(open(product, "DEFECTIVE", 1, serials(1)), "$.data.lines[0].equipment.id");
        warranty(UUID.fromString(original));
        repairOut(product, "DEFECTIVE", 1, "[\"%s\"]".formatted(original));
        String newSerial = newCode("RS");

        MvcTestResult result = repairIn(
                product, 1, null, "[{\"equipmentId\":\"%s\",\"newSerialNo\":\"%s\"}]".formatted(original, newSerial));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].equipment.id")
                .isEqualTo(original);
        String created = read(result, "$.data.lines[1].equipment.id");
        assertThat(created).isNotEqualTo(original);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[1].equipment.serialNo")
                .isEqualTo(newSerial);

        MvcTestResult old = fixtures.get(operator, "/api/v1/equipment/{id}", original);
        assertThat(old).bodyJson().extractingPath("$.data.status").isEqualTo("REPLACED");
        assertThat(old)
                .bodyJson()
                .extractingPath("$.data.replacedByEquipmentId")
                .isEqualTo(created);
        MvcTestResult next = fixtures.get(operator, "/api/v1/equipment/{id}", created);
        assertThat(next).bodyJson().extractingPath("$.data.status").isEqualTo("INSPECTION");
        assertThat(next).bodyJson().extractingPath("$.data.replacesEquipmentId").isEqualTo(original);
        assertThat(next).bodyJson().extractingPath("$.data.warranty.endDate").isEqualTo("2030-12-31");
        assertThat(jdbc.sql("SELECT inherited_from_equipment_id FROM equipment.warranties WHERE equipment_id = :id")
                        .param("id", UUID.fromString(created))
                        .query(UUID.class)
                        .single())
                .isEqualTo(UUID.fromString(original));
    }

    @Test
    void 수리처_재고보다_많이_받을_수_없다() {
        UUID product = fixtures.product(false);
        open(product, "DEFECTIVE", 2, null);
        repairOut(product, "DEFECTIVE", 1, null);

        MvcTestResult result = repairIn(product, 2, null, null);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("STOCK_INSUFFICIENT");
    }

    @Test
    void 다른_시리얼_수리_받기를_취소하면_새_장비는_입고_취소되고_원래_장비는_수리처로_돌아간다() {
        UUID product = fixtures.product(true);
        String original = read(open(product, "DEFECTIVE", 1, serials(1)), "$.data.lines[0].equipment.id");
        repairOut(product, "DEFECTIVE", 1, "[\"%s\"]".formatted(original));
        MvcTestResult received = repairIn(
                product,
                1,
                null,
                "[{\"equipmentId\":\"%s\",\"newSerialNo\":\"%s\"}]".formatted(original, newCode("RS")));
        String created = read(received, "$.data.lines[1].equipment.id");

        MvcTestResult reversal = reverse(read(received, "$.data.id"));

        assertThat(reversal).hasStatus(HttpStatus.CREATED);
        MvcTestResult old = fixtures.get(operator, "/api/v1/equipment/{id}", original);
        assertThat(old).bodyJson().extractingPath("$.data.status").isEqualTo("IN_REPAIR");
        assertThat(old).bodyJson().extractingPath("$.data.currentLocation.id").isEqualTo(repair.toString());
        assertThat(old)
                .bodyJson()
                .extractingPath("$.data.replacedByEquipmentId")
                .isNull();
        assertThat(fixtures.get(operator, "/api/v1/equipment/{id}", created))
                .bodyJson()
                .extractingPath("$.data.status")
                .isEqualTo("RECEIPT_CANCELLED");
        assertThat(fixtures.balance(product, repair, "IN_REPAIR")).isEqualTo(1);
        assertThat(fixtures.balance(product, warehouse, "INSPECTION")).isZero();
    }

    @Test
    void 수리_보내기를_취소하면_창고로_돌아온다() {
        UUID product = fixtures.product(true);
        String equipment = read(open(product, "DEFECTIVE", 1, serials(1)), "$.data.lines[0].equipment.id");
        MvcTestResult sent = repairOut(product, "DEFECTIVE", 1, "[\"%s\"]".formatted(equipment));

        assertThat(reverse(read(sent, "$.data.id"))).hasStatus(HttpStatus.CREATED);

        assertThat(fixtures.get(operator, "/api/v1/equipment/{id}", equipment))
                .bodyJson()
                .extractingPath("$.data.status")
                .isEqualTo("DEFECTIVE");
        assertThat(fixtures.balance(product, warehouse, "DEFECTIVE")).isEqualTo(1);
        assertThat(fixtures.balance(product, repair, "IN_REPAIR")).isZero();
    }

    @Test
    void 재고_처리_권한이_있어야_한다() {
        Cookie viewer = new TestLogins(mvc, jdbc, passwordEncoder).loginWithPermissions("AUDIT_VIEW");
        UUID product = fixtures.product(false);

        assertThat(fixtures.post(viewer, OUT, outBody(product, "AVAILABLE", 1, null)))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.post(viewer, IN, inBody(product, 1, null, null))).hasStatus(HttpStatus.FORBIDDEN);
    }

    private MvcTestResult open(UUID product, String condition, int quantity, String serials) {
        MvcTestResult result =
                fixtures.opening(adjuster, fixtures.cutover(), product, warehouse, condition, quantity, serials);
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return result;
    }

    private MvcTestResult repairOut(UUID product, String condition, int quantity, String equipmentIds) {
        return fixtures.post(operator, OUT, outBody(product, condition, quantity, equipmentIds));
    }

    private String outBody(UUID product, String condition, int quantity, String equipmentIds) {
        return """
                {"businessDate":"%s","repairLocationId":"%s","note":"수리","lines":[{"productId":"%s",
                 "fromLocationId":"%s","stockCondition":"%s","quantity":%d,"equipmentIds":%s}]}
                """.formatted(today(), repair, product, warehouse, condition, quantity, equipmentIds);
    }

    private MvcTestResult repairIn(UUID product, int quantity, String sourceId, String equipment) {
        return fixtures.post(operator, IN, inBody(product, quantity, sourceId, equipment));
    }

    private String inBody(UUID product, int quantity, String sourceId, String equipment) {
        return """
                {"businessDate":"%s","repairLocationId":"%s","toLocationId":"%s","sourceTransactionId":%s,
                 "lines":[{"productId":"%s","quantity":%d,"equipment":%s}]}
                """.formatted(today(), repair, warehouse, sourceId, product, quantity, equipment);
    }

    private MvcTestResult reverse(String transactionId) {
        return fixtures.post(
                operator,
                "/api/v1/inventory/stock-transaction/%s/reversal".formatted(transactionId),
                "{\"reason\":\"잘못 넣음\"}");
    }

    private void warranty(UUID equipment) {
        jdbc.sql("""
                        INSERT INTO equipment.warranties (equipment_id, status, start_date, end_date, basis, created_by)
                        VALUES (:id, 'CONFIRMED', DATE '2025-01-01', DATE '2030-12-31', 'DELIVERY', uuidv7())
                        """).param("id", equipment).update();
    }

    private static String serials(int count) {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < count; i++) {
            json.append(i == 0 ? "" : ",")
                    .append("{\"serialNo\":\"")
                    .append(newCode("SN"))
                    .append("\"}");
        }
        return json.append("]").toString();
    }
}
