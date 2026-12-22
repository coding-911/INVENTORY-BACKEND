package kr.co.unipoint.asset.delivery;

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

/** 고객 반품 받기·교체해 주기·공급사에 반품과 그 처리 취소 (API 목록, 재고 원장 처리 규칙 5.1·5.3·5.5·10절, INV-07). {@code STOCK_OPERATE}. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ReturnApiTest {

    private static final String CUSTOMER_RETURN = "/api/v1/delivery/customer-return";
    private static final String EXCHANGE = "/api/v1/delivery/exchange";
    private static final String SUPPLIER_RETURN = "/api/v1/delivery/supplier-return";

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
    UUID returnLocation;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        adjuster = logins.loginWithPermissions("STOCK_ADJUST");
        operator = logins.loginWithPermissions("STOCK_OPERATE");
        location = fixtures.internalLocation();
        returnLocation = fixtures.internalLocation();
    }

    // ---- 고객 반품 ----

    @Test
    void 수량_제품을_반품_받으면_검수_대기로_들어오고_납품_반품_수량과_매출_처리_수량이_바뀐다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 10, null);
        UUID sales = document("SALES", "CONFIRMED");
        UUID salesLine = line(sales, product, 5);
        MvcTestResult issued = issue(sales, salesLine, 5, null);
        String deliveryLine = read(issued, "$.data.delivery.lines[0].id");

        MvcTestResult result =
                fixtures.post(operator, CUSTOMER_RETURN, """
                {"businessDate":"%s","locationId":"%s","reason":"초기 불량",
                 "lines":[{"deliveryLineId":"%s","quantity":2}]}
                """.formatted(today(), returnLocation, deliveryLine));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.transactionType").isEqualTo("CUSTOMER_RETURN");
        assertThat(result).bodyJson().extractingPath("$.data.source.type").isEqualTo("PROJECT");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.source.id")
                .isEqualTo(projectOf(sales).toString());
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.counterpartyPartner.id")
                .isEqualTo(partnerOf(sales).toString());
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].quantityDelta")
                .isEqualTo(2);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].tradeLineId")
                .isEqualTo(salesLine.toString());
        assertThat(fixtures.balance(product, returnLocation, "INSPECTION")).isEqualTo(2);
        assertThat(returned(deliveryLine)).isEqualTo(2);
        assertThat(fulfilled(salesLine)).isEqualTo(3);
        assertThat(status(sales)).isEqualTo("CONFIRMED");

        MvcTestResult delivery =
                fixtures.get(operator, "/api/v1/delivery/{id}", (String) read(issued, "$.data.delivery.id"));
        assertThat(delivery)
                .bodyJson()
                .extractingPath("$.data.returns[0].quantity")
                .isEqualTo(2);
    }

    @Test
    void 납품_수량보다_많이_반품할_수_없다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 10, null);
        UUID sales = document("SALES", "CONFIRMED");
        UUID salesLine = line(sales, product, 5);
        String deliveryLine = read(issue(sales, salesLine, 3, null), "$.data.delivery.lines[0].id");
        customerReturnQuantity(deliveryLine, 2);

        MvcTestResult result = customerReturnQuantity(deliveryLine, 2);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("RETURN_EXCEEDS_DELIVERED");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.details.returnable")
                .isEqualTo(1);
        assertThat(returned(deliveryLine)).isEqualTo(2);
    }

    @Test
    void 시리얼_장비를_반품_받으면_검수_대기가_되고_취소하면_다시_납품_완료가_된다() {
        UUID product = fixtures.product(true);
        String equipment = openSerial(product);
        UUID sales = document("SALES", "CONFIRMED");
        UUID salesLine = line(sales, product, 1);
        MvcTestResult issued = issue(sales, salesLine, 1, "\"equipmentIds\":[\"%s\"]".formatted(equipment));
        String deliveryLine = read(issued, "$.data.delivery.lines[0].id");
        assertThat(status(sales)).isEqualTo("COMPLETED");
        String deliveredDate =
                read(fixtures.get(operator, "/api/v1/equipment/{id}", equipment), "$.data.lastEventDate");

        MvcTestResult result = customerReturnEquipment(equipment);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        MvcTestResult returnedEquipment = fixtures.get(operator, "/api/v1/equipment/{id}", equipment);
        assertThat(returnedEquipment).bodyJson().extractingPath("$.data.status").isEqualTo("INSPECTION");
        assertThat(returnedEquipment)
                .bodyJson()
                .extractingPath("$.data.currentLocation.id")
                .isEqualTo(returnLocation.toString());
        assertThat(returnedEquipment)
                .bodyJson()
                .extractingPath("$.data.project")
                .isNull();
        assertThat(returnedEquipment)
                .bodyJson()
                .extractingPath("$.data.deliveredPartner")
                .isNull();
        assertThat(returned(deliveryLine)).isEqualTo(1);
        assertThat(fulfilled(salesLine)).isZero();
        assertThat(status(sales)).isEqualTo("CONFIRMED");

        MvcTestResult reversal = reverse((String) read(result, "$.data.id"));

        assertThat(reversal).hasStatus(HttpStatus.CREATED);
        MvcTestResult back = fixtures.get(operator, "/api/v1/equipment/{id}", equipment);
        assertThat(back).bodyJson().extractingPath("$.data.status").isEqualTo("DELIVERED");
        assertThat(back).bodyJson().extractingPath("$.data.lastEventDate").isEqualTo(deliveredDate);
        assertThat(back).bodyJson().extractingPath("$.data.currentLocation").isNull();
        assertThat(back)
                .bodyJson()
                .extractingPath("$.data.project.id")
                .isEqualTo(projectOf(sales).toString());
        assertThat(back)
                .bodyJson()
                .extractingPath("$.data.deliveredPartner.id")
                .isEqualTo(partnerOf(sales).toString());
        assertThat(fixtures.balance(product, returnLocation, "INSPECTION")).isZero();
        assertThat(returned(deliveryLine)).isZero();
        assertThat(fulfilled(salesLine)).isEqualTo(1);
        assertThat(status(sales)).isEqualTo("COMPLETED");
        assertThat(jdbc.sql("SELECT count(*) FROM delivery.delivery_returns WHERE cancelled_at IS NULL"
                                + " AND delivery_line_id = :id")
                        .param("id", UUID.fromString(deliveryLine))
                        .query(Integer.class)
                        .single())
                .isZero();
    }

    @Test
    void 반품을_받은_출고는_취소할_수_없다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 10, null);
        UUID sales = document("SALES", "CONFIRMED");
        UUID salesLine = line(sales, product, 5);
        MvcTestResult issued = issue(sales, salesLine, 3, null);
        customerReturnQuantity(read(issued, "$.data.delivery.lines[0].id"), 1);

        MvcTestResult result = reverse((String) read(issued, "$.data.transaction.id"));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("REVERSAL_NOT_ALLOWED");
        assertThat(result).bodyJson().extractingPath("$.data.details.reason").isEqualTo("RETURNED");
    }

    @Test
    void 프로젝트나_납품처가_다른_것을_한_번에_반품_받을_수_없다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 10, null);
        UUID first = document("SALES", "CONFIRMED");
        UUID second = document("SALES", "CONFIRMED");
        String a = read(issue(first, line(first, product, 2), 2, null), "$.data.delivery.lines[0].id");
        String b = read(issue(second, line(second, product, 2), 2, null), "$.data.delivery.lines[0].id");

        MvcTestResult result = fixtures.post(operator, CUSTOMER_RETURN, """
                {"businessDate":"%s","locationId":"%s","reason":"반품",
                 "lines":[{"deliveryLineId":"%s","quantity":1},{"deliveryLineId":"%s","quantity":1}]}
                """.formatted(today(), returnLocation, a, b));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("lines[1]");
    }

    @Test
    void 납품_완료가_아닌_장비는_반품_받을_수_없다() {
        String equipment = openSerial(fixtures.product(true));

        MvcTestResult result = customerReturnEquipment(equipment);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("EQUIPMENT_STATE_INVALID");
    }

    @Test
    void 기준일_이전_납품_장비는_납품_기록_없이_반품_받는다() {
        UUID project = project();
        UUID customer = fixtures.partner();
        UUID product = fixtures.product(true);
        MvcTestResult registered = fixtures.post(adjuster, "/api/v1/equipment/pre-cutover-delivery", """
                {"items":[{"productId":"%s","serialNo":"%s","deliveredPartnerId":"%s","projectId":"%s",
                 "deliveredDate":"%s"}]}
                """.formatted(
                product, newCode("SN"), customer, project, fixtures.cutover().minusDays(1)));
        assertThat(registered).hasStatus(HttpStatus.CREATED);
        String equipment = read(registered, "$.data[0].id");

        MvcTestResult result = customerReturnEquipment(equipment);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.source.id").isEqualTo(project.toString());
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].tradeLineId")
                .isNull();
        assertThat(fixtures.balance(product, returnLocation, "INSPECTION")).isEqualTo(1);
    }

    // ---- 교체해 주기 ----

    @Test
    void INV07_교체하면_회수_장비는_검수_대기_대체_장비는_같은_납품처로_보증을_승계한다() {
        UUID product = fixtures.product(true);
        String original = openSerial(product);
        String replacement = openSerial(product);
        UUID sales = document("SALES", "CONFIRMED");
        UUID salesLine = line(sales, product, 1);
        issue(sales, salesLine, 1, "\"equipmentIds\":[\"%s\"]".formatted(original));
        warranty(UUID.fromString(original));

        MvcTestResult result = exchange(original, replacement, null);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.transactionType").isEqualTo("EXCHANGE");
        assertThat(result).bodyJson().extractingPath("$.data.lines.length()").isEqualTo(2);
        assertThat((String) read(result, "$.data.lines[0].pairId")).isEqualTo(read(result, "$.data.lines[1].pairId"));
        MvcTestResult o = fixtures.get(operator, "/api/v1/equipment/{id}", original);
        assertThat(o).bodyJson().extractingPath("$.data.status").isEqualTo("INSPECTION");
        assertThat(o).bodyJson().extractingPath("$.data.project").isNull();
        assertThat(replacedBy(original)).isEqualTo(UUID.fromString(replacement));
        MvcTestResult r = fixtures.get(operator, "/api/v1/equipment/{id}", replacement);
        assertThat(r).bodyJson().extractingPath("$.data.status").isEqualTo("DELIVERED");
        assertThat(r)
                .bodyJson()
                .extractingPath("$.data.project.id")
                .isEqualTo(projectOf(sales).toString());
        assertThat(r)
                .bodyJson()
                .extractingPath("$.data.deliveredPartner.id")
                .isEqualTo(partnerOf(sales).toString());
        assertThat(warrantyEnd(replacement)).isEqualTo("2030-12-31");
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isZero();
        assertThat(fixtures.balance(product, returnLocation, "INSPECTION")).isEqualTo(1);
        assertThat(fulfilled(salesLine)).isEqualTo(1);
    }

    @Test
    void 교체로_보증을_넘긴_장비를_다시_납품하면_보증을_한_번만_끊어_미확인으로_둔다() {
        UUID product = fixtures.product(true);
        String original = openSerial(product);
        String replacement = openSerial(product);
        UUID sales = document("SALES", "CONFIRMED");
        issue(sales, line(sales, product, 1), 1, "\"equipmentIds\":[\"%s\"]".formatted(original));
        warranty(UUID.fromString(original));
        assertThat(exchange(original, replacement, null)).hasStatus(HttpStatus.CREATED);
        UUID again = document("SALES", "CONFIRMED");
        sendAgain(product, again, original);

        MvcTestResult w = fixtures.get(operator, "/api/v1/equipment/{id}/warranty", original);
        assertThat(w).bodyJson().extractingPath("$.data.status").isEqualTo("UNKNOWN");
        assertThat(w).bodyJson().extractingPath("$.data.endDate").isNull();
        assertThat(w).bodyJson().extractingPath("$.data.changes[0].reason").isEqualTo("다시 납품: 교체로 넘긴 보증을 끊음");
        // 넘겨받은 장비의 보증은 그대로다.
        assertThat(warrantyEnd(replacement)).isEqualTo("2030-12-31");

        // 끊은 뒤 넣은 보증은 돌려받아 다시 내보내도 지우지 않는다.
        jdbc.sql("""
                        UPDATE equipment.warranties SET status = 'CONFIRMED', start_date = CURRENT_DATE,
                            end_date = DATE '2032-01-31' WHERE equipment_id = :id
                        """).param("id", UUID.fromString(original)).update();
        assertThat(customerReturnEquipment(original)).hasStatus(HttpStatus.CREATED);
        UUID third = document("SALES", "CONFIRMED");
        sendAgain(product, third, original);
        assertThat(warrantyEnd(original)).isEqualTo("2032-01-31");
    }

    /** 반품 위치에서 검수를 마치고 그 매출서로 다시 출고한다. */
    private void sendAgain(UUID product, UUID sales, String equipment) {
        assertThat(fixtures.post(operator, "/api/v1/inventory/inspection-result", """
                {"businessDate":"%s","lines":[{"productId":"%s","locationId":"%s","fromCondition":"INSPECTION",
                 "toCondition":"AVAILABLE","quantity":1,"equipmentIds":["%s"]}]}
                """.formatted(
                                today(), product, returnLocation, equipment)))
                .hasStatus(HttpStatus.CREATED);
        assertThat(fixtures.post(operator, "/api/v1/delivery/issue", """
                {"businessDate":"%s","tradeDocumentId":"%s","lines":[
                 {"tradeLineId":"%s","locationId":"%s","quantity":1,"equipmentIds":["%s"]}]}
                """.formatted(
                                today(), sales, line(sales, product, 1), returnLocation, equipment)))
                .hasStatus(HttpStatus.CREATED);
    }

    @Test
    void 교체에서_보증_기간을_정하면_변경_이력이_남고_취소하면_모두_되돌린다() {
        UUID product = fixtures.product(true);
        String original = openSerial(product);
        String replacement = openSerial(product);
        UUID sales = document("SALES", "CONFIRMED");
        issue(sales, line(sales, product, 1), 1, "\"equipmentIds\":[\"%s\"]".formatted(original));
        warranty(UUID.fromString(original));

        MvcTestResult result = exchange(
                original,
                replacement,
                "\"warranty\":{\"startDate\":\"%s\",\"endDate\":\"2031-06-30\"}".formatted(today()));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(warrantyEnd(replacement)).isEqualTo("2031-06-30");
        assertThat(jdbc.sql("""
                                SELECT c.old_end_date::text FROM equipment.warranty_changes c
                                JOIN equipment.warranties w ON w.id = c.warranty_id
                                WHERE w.equipment_id = :id
                                """)
                        .param("id", UUID.fromString(replacement))
                        .query(String.class)
                        .single())
                .isEqualTo("2030-12-31");

        MvcTestResult reversal = reverse((String) read(result, "$.data.id"));

        assertThat(reversal).hasStatus(HttpStatus.CREATED);
        MvcTestResult o = fixtures.get(operator, "/api/v1/equipment/{id}", original);
        assertThat(o).bodyJson().extractingPath("$.data.status").isEqualTo("DELIVERED");
        assertThat(o)
                .bodyJson()
                .extractingPath("$.data.project.id")
                .isEqualTo(projectOf(sales).toString());
        assertThat(replacedBy(original)).isNull();
        MvcTestResult r = fixtures.get(operator, "/api/v1/equipment/{id}", replacement);
        assertThat(r).bodyJson().extractingPath("$.data.status").isEqualTo("IN_STOCK");
        assertThat(r).bodyJson().extractingPath("$.data.currentLocation.id").isEqualTo(location.toString());
        assertThat(r).bodyJson().extractingPath("$.data.project").isNull();
        assertThat(warrantyEnd(replacement)).isNull();
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(1);
    }

    @Test
    void 원래_장비의_보증이_미확인이면_대체_장비도_미확인으로_시작하고_원래_장비를_남긴다() {
        UUID product = fixtures.product(true);
        String original = openSerial(product);
        String replacement = openSerial(product);
        UUID sales = document("SALES", "CONFIRMED");
        issue(sales, line(sales, product, 1), 1, "\"equipmentIds\":[\"%s\"]".formatted(original));

        assertThat(exchange(original, replacement, null)).hasStatus(HttpStatus.CREATED);

        MvcTestResult w = fixtures.get(operator, "/api/v1/equipment/{id}/warranty", replacement);
        assertThat(w).bodyJson().extractingPath("$.data.status").isEqualTo("UNKNOWN");
        assertThat(w)
                .bodyJson()
                .extractingPath("$.data.inheritedFrom.equipmentId")
                .isEqualTo(original);
        assertThat(w).bodyJson().extractingPath("$.data.version").isEqualTo(0);
    }

    @Test
    void 대체_장비에_있던_보증은_승계로_바꾸고_취소하면_그_보증으로_되돌린다() {
        UUID product = fixtures.product(true);
        String original = openSerial(product);
        String replacement = openSerial(product);
        UUID sales = document("SALES", "CONFIRMED");
        issue(sales, line(sales, product, 1), 1, "\"equipmentIds\":[\"%s\"]".formatted(original));
        warranty(UUID.fromString(original));
        jdbc.sql("""
                        INSERT INTO equipment.warranties (equipment_id, status, start_date, end_date, basis, created_by)
                        VALUES (:id, 'CONFIRMED', DATE '2026-01-01', DATE '2027-06-30', 'PURCHASE', uuidv7())
                        """).param("id", UUID.fromString(replacement)).update();

        MvcTestResult result = exchange(original, replacement, null);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        MvcTestResult w = fixtures.get(operator, "/api/v1/equipment/{id}/warranty", replacement);
        assertThat(w).bodyJson().extractingPath("$.data.endDate").isEqualTo("2030-12-31");
        assertThat(w)
                .bodyJson()
                .extractingPath("$.data.inheritedFrom.equipmentId")
                .isEqualTo(original);
        assertThat(w).bodyJson().extractingPath("$.data.changes[0].oldEndDate").isEqualTo("2027-06-30");

        assertThat(reverse((String) read(result, "$.data.id"))).hasStatus(HttpStatus.CREATED);

        MvcTestResult back = fixtures.get(operator, "/api/v1/equipment/{id}/warranty", replacement);
        assertThat(back).bodyJson().extractingPath("$.data.status").isEqualTo("CONFIRMED");
        assertThat(back).bodyJson().extractingPath("$.data.startDate").isEqualTo("2026-01-01");
        assertThat(back).bodyJson().extractingPath("$.data.endDate").isEqualTo("2027-06-30");
        assertThat(back).bodyJson().extractingPath("$.data.inheritedFrom").isNull();
        assertThat(back).bodyJson().extractingPath("$.data.changes").asArray().hasSize(2);
    }

    @Test
    void 대체_장비에_있던_보증을_정한_기간으로_바꾸고_취소하면_되돌린다() {
        UUID product = fixtures.product(true);
        String original = openSerial(product);
        String replacement = openSerial(product);
        UUID sales = document("SALES", "CONFIRMED");
        issue(sales, line(sales, product, 1), 1, "\"equipmentIds\":[\"%s\"]".formatted(original));
        jdbc.sql("""
                        INSERT INTO equipment.warranties (equipment_id, status, start_date, end_date, basis, created_by)
                        VALUES (:id, 'CONFIRMED', DATE '2026-01-01', DATE '2027-06-30', 'PURCHASE', uuidv7())
                        """).param("id", UUID.fromString(replacement)).update();

        MvcTestResult result = exchange(
                original,
                replacement,
                "\"warranty\":{\"startDate\":\"%s\",\"endDate\":\"2031-06-30\"}".formatted(today()));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(warrantyEnd(replacement)).isEqualTo("2031-06-30");
        assertThat(reverse((String) read(result, "$.data.id"))).hasStatus(HttpStatus.CREATED);
        assertThat(warrantyEnd(replacement)).isEqualTo("2027-06-30");
    }

    @Test
    void 배정된_장비는_같은_프로젝트_배정이라도_대체_장비로_줄_수_없다() {
        UUID product = fixtures.product(true);
        String original = openSerial(product);
        String replacement = openSerial(product);
        UUID sales = document("SALES", "CONFIRMED");
        issue(sales, line(sales, product, 1), 1, "\"equipmentIds\":[\"%s\"]".formatted(original));
        assertThat(fixtures.post(operator, "/api/v1/allocation", """
                        {"projectId":"%s","productId":"%s","equipmentId":"%s"}
                        """.formatted(projectOf(sales), product, replacement)))
                .hasStatus(HttpStatus.CREATED);

        MvcTestResult result = exchange(original, replacement, null);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("ALLOCATION_SHORTAGE");
        MvcTestResult o = fixtures.get(operator, "/api/v1/equipment/{id}", original);
        assertThat(o).bodyJson().extractingPath("$.data.status").isEqualTo("DELIVERED");
    }

    @Test
    void 다른_제품의_장비로는_교체할_수_없다() {
        UUID product = fixtures.product(true);
        String original = openSerial(product);
        String other = openSerial(fixtures.product(true));
        UUID sales = document("SALES", "CONFIRMED");
        issue(sales, line(sales, product, 1), 1, "\"equipmentIds\":[\"%s\"]".formatted(original));

        MvcTestResult result = exchange(original, other, null);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("items[0].replacementEquipmentId");
    }

    // ---- 공급사에 반품 ----

    @Test
    void 교환_요청으로_반품하면_재고가_줄고_발주_잔량이_다시_생긴다() {
        UUID product = fixtures.product(false);
        UUID purchase = document("PURCHASE", "CONFIRMED");
        UUID purchaseLine = line(purchase, product, 5);
        receive(purchase, purchaseLine, 5, null);
        assertThat(status(purchase)).isEqualTo("COMPLETED");

        MvcTestResult result = supplierReturn(purchase, purchaseLine, "EXCHANGE_REQUEST", 2, null);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.transactionType").isEqualTo("SUPPLIER_RETURN");
        assertThat(result).bodyJson().extractingPath("$.data.source.type").isEqualTo("TRADE_DOCUMENT");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].quantityDelta")
                .isEqualTo(-2);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].tradeLineId")
                .isEqualTo(purchaseLine.toString());
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(3);
        assertThat(fulfilled(purchaseLine)).isEqualTo(3);
        assertThat(status(purchase)).isEqualTo("CONFIRMED");

        assertThat(reverse((String) read(result, "$.data.id"))).hasStatus(HttpStatus.CREATED);
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(5);
        assertThat(fulfilled(purchaseLine)).isEqualTo(5);
        assertThat(status(purchase)).isEqualTo("COMPLETED");
    }

    @Test
    void 환불로_반품하면_발주_수량이_줄고_변경_이력이_남는다() {
        UUID product = fixtures.product(false);
        UUID purchase = document("PURCHASE", "CONFIRMED");
        UUID purchaseLine = line(purchase, product, 5);
        receive(purchase, purchaseLine, 5, null);

        MvcTestResult result = supplierReturn(purchase, purchaseLine, "REFUND", 2, null);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(quantity(purchaseLine)).isEqualTo(3);
        assertThat(fulfilled(purchaseLine)).isEqualTo(3);
        assertThat(status(purchase)).isEqualTo("COMPLETED");
        assertThat(jdbc.sql("""
                                SELECT old_value || '>' || new_value FROM project.trade_document_changes
                                WHERE line_id = :id AND field_name = 'quantity'
                                """).param("id", purchaseLine).query(String.class).single())
                .isEqualTo("5>3");

        assertThat(reverse((String) read(result, "$.data.id"))).hasStatus(HttpStatus.CREATED);
        assertThat(quantity(purchaseLine)).isEqualTo(5);
        assertThat(fulfilled(purchaseLine)).isEqualTo(5);
    }

    @Test
    void 들어온_수량보다_많이_공급사에_반품할_수_없다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 10, null);
        UUID purchase = document("PURCHASE", "CONFIRMED");
        UUID purchaseLine = line(purchase, product, 5);
        receive(purchase, purchaseLine, 2, null);

        MvcTestResult result = supplierReturn(purchase, purchaseLine, "EXCHANGE_REQUEST", 3, null);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("RETURN_EXCEEDS_DELIVERED");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.details.returnable")
                .isEqualTo(2);
    }

    @Test
    void 시리얼_장비를_공급사에_반품하면_공급사_반품으로_끝나고_취소하면_재고로_돌아온다() {
        UUID product = fixtures.product(true);
        UUID purchase = document("PURCHASE", "CONFIRMED");
        UUID purchaseLine = line(purchase, product, 1);
        MvcTestResult received =
                receive(purchase, purchaseLine, 1, "\"serials\":[{\"serialNo\":\"%s\"}]".formatted(newCode("SN")));
        String equipment = read(received, "$.data.lines[0].equipment.id");

        MvcTestResult result = supplierReturn(
                purchase, purchaseLine, "EXCHANGE_REQUEST", 1, "\"equipmentIds\":[\"%s\"]".formatted(equipment));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        MvcTestResult ended = fixtures.get(operator, "/api/v1/equipment/{id}", equipment);
        assertThat(ended).bodyJson().extractingPath("$.data.status").isEqualTo("RETURNED_TO_SUPPLIER");
        assertThat(ended).bodyJson().extractingPath("$.data.currentLocation").isNull();

        assertThat(reverse((String) read(result, "$.data.id"))).hasStatus(HttpStatus.CREATED);
        MvcTestResult back = fixtures.get(operator, "/api/v1/equipment/{id}", equipment);
        assertThat(back).bodyJson().extractingPath("$.data.status").isEqualTo("IN_STOCK");
        assertThat(back).bodyJson().extractingPath("$.data.currentLocation.id").isEqualTo(location.toString());
    }

    @Test
    void EQ11_교환_요청으로_반품한_장비를_대신_받으면_서로_이어지고_입고를_취소하면_끊긴다() {
        UUID product = fixtures.product(true);
        UUID purchase = document("PURCHASE", "CONFIRMED");
        UUID purchaseLine = line(purchase, product, 1);
        String returned = read(
                receive(purchase, purchaseLine, 1, "\"serials\":[{\"serialNo\":\"%s\"}]".formatted(newCode("SN"))),
                "$.data.lines[0].equipment.id");
        supplierReturn(purchase, purchaseLine, "EXCHANGE_REQUEST", 1, "\"equipmentIds\":[\"%s\"]".formatted(returned));
        assertThat(fixtures.get(operator, "/api/v1/equipment?exchangeDocumentId={id}", purchase))
                .bodyJson()
                .extractingPath("$.data.items[*].id")
                .asArray()
                .containsExactly(returned);

        MvcTestResult received = receive(
                purchase,
                purchaseLine,
                1,
                "\"serials\":[{\"serialNo\":\"%s\",\"replacesEquipmentId\":\"%s\"}]"
                        .formatted(newCode("SN"), returned));

        assertThat(received).hasStatus(HttpStatus.CREATED);
        String replacement = read(received, "$.data.lines[0].equipment.id");
        assertThat(fixtures.get(operator, "/api/v1/equipment/{id}", returned))
                .bodyJson()
                .extractingPath("$.data.replacedByEquipmentId")
                .isEqualTo(replacement);
        assertThat(fixtures.get(operator, "/api/v1/equipment/{id}", replacement))
                .bodyJson()
                .extractingPath("$.data.replacesEquipmentId")
                .isEqualTo(returned);
        assertThat(fixtures.get(operator, "/api/v1/equipment?exchangeDocumentId={id}", purchase))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(0);

        assertThat(reverse((String) read(received, "$.data.id"))).hasStatus(HttpStatus.CREATED);
        assertThat(fixtures.get(operator, "/api/v1/equipment/{id}", returned))
                .bodyJson()
                .extractingPath("$.data.replacedByEquipmentId")
                .isNull();
    }

    @Test
    void EQ11_교환_요청으로_반품하지_않은_장비는_대신_받는_장비로_고를_수_없다() {
        UUID product = fixtures.product(true);
        UUID purchase = document("PURCHASE", "CONFIRMED");
        UUID purchaseLine = line(purchase, product, 2);
        String inStock = read(
                receive(purchase, purchaseLine, 1, "\"serials\":[{\"serialNo\":\"%s\"}]".formatted(newCode("SN"))),
                "$.data.lines[0].equipment.id");

        MvcTestResult result = fixtures.post(operator, "/api/v1/delivery/receipt", """
                {"businessDate":"%s","tradeDocumentId":"%s","lines":[
                 {"tradeLineId":"%s","locationId":"%s","stockCondition":"AVAILABLE","quantity":1,
                  "serials":[{"serialNo":"%s","replacesEquipmentId":"%s"}]}]}
                """.formatted(
                        today(), purchase, purchaseLine, location, newCode("SN"), inStock));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("EQUIPMENT_STATE_INVALID");
    }

    @Test
    void 다른_입고로_들어온_장비는_그_품목으로_반품할_수_없다() {
        UUID product = fixtures.product(true);
        String opened = openSerial(product);
        UUID purchase = document("PURCHASE", "CONFIRMED");
        UUID purchaseLine = line(purchase, product, 1);
        receive(purchase, purchaseLine, 1, "\"serials\":[{\"serialNo\":\"%s\"}]".formatted(newCode("SN")));

        MvcTestResult result = supplierReturn(
                purchase, purchaseLine, "EXCHANGE_REQUEST", 1, "\"equipmentIds\":[\"%s\"]".formatted(opened));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("EQUIPMENT_STATE_INVALID");
    }

    @Test
    void 발주_외_입고는_검수_대기에서_바로_돌려보내고_그_입고로_들어온_수량까지만_된다() {
        UUID product = fixtures.product(false);
        MvcTestResult unplanned = fixtures.post(operator, "/api/v1/inventory/unplanned-receipt", """
                {"businessDate":"%s","counterpartyPartnerId":"%s","reasonCode":"MIS_SHIPMENT",
                 "reason":"다른 모델 도착","reviewerId":"%s","lines":[{"productId":"%s","locationId":"%s","quantity":2}]}
                """.formatted(
                        today(), fixtures.partner(), logins.approver(), product, location));
        assertThat(unplanned).hasStatus(HttpStatus.CREATED);
        String receipt = read(unplanned, "$.data.transaction.id");

        MvcTestResult tooMany = unplannedReturn(receipt, product, 3);
        assertThat(tooMany).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(tooMany).bodyJson().extractingPath("$.code").isEqualTo("RETURN_EXCEEDS_DELIVERED");

        MvcTestResult result = unplannedReturn(receipt, product, 2);
        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.source.type").isEqualTo("STOCK_TRANSACTION");
        assertThat(result).bodyJson().extractingPath("$.data.source.id").isEqualTo(receipt);
        assertThat(fixtures.balance(product, location, "INSPECTION")).isZero();

        MvcTestResult again = unplannedReturn(receipt, product, 1);
        assertThat(again).bodyJson().extractingPath("$.code").isEqualTo("RETURN_EXCEEDS_DELIVERED");
    }

    @Test
    void 공급사에_반품한_발주_입고는_반품을_먼저_취소해야_취소된다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 10, null);
        UUID purchase = document("PURCHASE", "CONFIRMED");
        UUID purchaseLine = line(purchase, product, 5);
        String receipt = read(receive(purchase, purchaseLine, 5, null), "$.data.id");
        String returned = read(supplierReturn(purchase, purchaseLine, "EXCHANGE_REQUEST", 2, null), "$.data.id");

        MvcTestResult blocked = reverse(receipt);

        assertThat(blocked).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(blocked).bodyJson().extractingPath("$.code").isEqualTo("REVERSAL_NOT_ALLOWED");
        assertThat(blocked).bodyJson().extractingPath("$.data.details.reason").isEqualTo("SUPPLIER_RETURNED");
        assertThat(fulfilled(purchaseLine)).isEqualTo(3);

        assertThat(reverse(returned)).hasStatus(HttpStatus.CREATED);
        assertThat(reverse(receipt)).hasStatus(HttpStatus.CREATED);
        assertThat(fulfilled(purchaseLine)).isZero();
    }

    @Test
    void 공급사에_반품한_발주_외_입고는_반품을_먼저_취소해야_취소된다() {
        UUID product = fixtures.product(false);
        String first = unplanned(product, 2);
        unplanned(product, 5);
        String returned = read(unplannedReturn(first, product, 1), "$.data.id");

        MvcTestResult blocked = reverse(first);

        assertThat(blocked).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(blocked).bodyJson().extractingPath("$.data.details.reason").isEqualTo("SUPPLIER_RETURNED");

        assertThat(reverse(returned)).hasStatus(HttpStatus.CREATED);
        assertThat(reverse(first)).hasStatus(HttpStatus.CREATED);
        assertThat(fixtures.balance(product, location, "INSPECTION")).isEqualTo(5);
    }

    @Test
    void 반품_교체는_재고_처리_권한이_있어야_한다() {
        Cookie viewer = logins.loginWithPermissions();

        assertThat(fixtures.post(viewer, CUSTOMER_RETURN, """
                        {"businessDate":"%s","locationId":"%s","reason":"r","lines":[{"equipmentId":"%s"}]}
                        """.formatted(today(), location, UUID.randomUUID())))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.post(
                        viewer, EXCHANGE, """
                        {"businessDate":"%s","reason":"r","items":[{"returnedEquipmentId":"%s",
                         "receiveLocationId":"%s","replacementEquipmentId":"%s"}]}
                        """.formatted(today(), UUID.randomUUID(), location, UUID.randomUUID())))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.post(viewer, SUPPLIER_RETURN, """
                        {"businessDate":"%s","purchaseDocumentId":"%s","reasonCode":"REFUND","reason":"r",
                         "lines":[{"tradeLineId":"%s","locationId":"%s","quantity":1}]}
                        """.formatted(
                                today(), UUID.randomUUID(), UUID.randomUUID(), location)))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    // ---- 도움 ----

    private MvcTestResult customerReturnQuantity(String deliveryLine, int quantity) {
        return fixtures.post(operator, CUSTOMER_RETURN, """
                {"businessDate":"%s","locationId":"%s","reason":"불량",
                 "lines":[{"deliveryLineId":"%s","quantity":%d}]}
                """.formatted(today(), returnLocation, deliveryLine, quantity));
    }

    private MvcTestResult customerReturnEquipment(String equipment) {
        return fixtures.post(operator, CUSTOMER_RETURN, """
                {"businessDate":"%s","locationId":"%s","reason":"불량","lines":[{"equipmentId":"%s"}]}
                """.formatted(today(), returnLocation, equipment));
    }

    private MvcTestResult exchange(String original, String replacement, String extra) {
        return fixtures.post(operator, EXCHANGE, """
                {"businessDate":"%s","reason":"초기 불량 교체","items":[{"returnedEquipmentId":"%s",
                 "receiveLocationId":"%s","replacementEquipmentId":"%s"%s}]}
                """.formatted(
                        today(), original, returnLocation, replacement, extra == null ? "" : "," + extra));
    }

    private MvcTestResult supplierReturn(UUID document, UUID line, String reasonCode, int quantity, String extra) {
        return fixtures.post(operator, SUPPLIER_RETURN, """
                {"businessDate":"%s","purchaseDocumentId":"%s","reasonCode":"%s","reason":"불량 반품",
                 "lines":[{"tradeLineId":"%s","locationId":"%s","quantity":%d%s}]}
                """.formatted(
                        today(), document, reasonCode, line, location, quantity, extra == null ? "" : "," + extra));
    }

    private String unplanned(UUID product, int quantity) {
        MvcTestResult result = fixtures.post(operator, "/api/v1/inventory/unplanned-receipt", """
                {"businessDate":"%s","counterpartyPartnerId":"%s","reasonCode":"MIS_SHIPMENT",
                 "reason":"다른 모델 도착","reviewerId":"%s","lines":[{"productId":"%s","locationId":"%s","quantity":%d}]}
                """.formatted(
                        today(), fixtures.partner(), logins.approver(), product, location, quantity));
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return read(result, "$.data.transaction.id");
    }

    private MvcTestResult unplannedReturn(String receipt, UUID product, int quantity) {
        return fixtures.post(operator, SUPPLIER_RETURN, """
                {"businessDate":"%s","unplannedReceiptId":"%s","reasonCode":"REFUND","reason":"오배송 반송",
                 "lines":[{"productId":"%s","locationId":"%s","stockCondition":"INSPECTION","quantity":%d}]}
                """.formatted(today(), receipt, product, location, quantity));
    }

    private MvcTestResult issue(UUID document, UUID line, int quantity, String extra) {
        MvcTestResult result = fixtures.post(operator, "/api/v1/delivery/issue", """
                {"businessDate":"%s","tradeDocumentId":"%s","lines":[
                 {"tradeLineId":"%s","locationId":"%s","quantity":%d%s}]}
                """.formatted(
                        today(), document, line, location, quantity, extra == null ? "" : "," + extra));
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return result;
    }

    private MvcTestResult receive(UUID document, UUID line, int quantity, String extra) {
        MvcTestResult result = fixtures.post(operator, "/api/v1/delivery/receipt", """
                {"businessDate":"%s","tradeDocumentId":"%s","lines":[
                 {"tradeLineId":"%s","locationId":"%s","stockCondition":"AVAILABLE","quantity":%d%s}]}
                """.formatted(
                        today(), document, line, location, quantity, extra == null ? "" : "," + extra));
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return result;
    }

    private MvcTestResult reverse(String transactionId) {
        return fixtures.post(
                operator,
                "/api/v1/inventory/stock-transaction/%s/reversal".formatted(transactionId),
                "{\"reason\":\"잘못 넣음\"}");
    }

    private String openSerial(UUID product) {
        MvcTestResult opened =
                fixtures.open(adjuster, product, location, 1, "[{\"serialNo\":\"%s\"}]".formatted(newCode("SN")));
        return read(opened, "$.data.lines[0].equipment.id");
    }

    private void warranty(UUID equipment) {
        jdbc.sql("""
                        INSERT INTO equipment.warranties (equipment_id, status, start_date, end_date, basis, created_by)
                        VALUES (:id, 'CONFIRMED', DATE '2025-01-01', DATE '2030-12-31', 'DELIVERY', uuidv7())
                        """).param("id", equipment).update();
    }

    private String warrantyEnd(String equipment) {
        return jdbc.sql("SELECT end_date::text FROM equipment.warranties WHERE equipment_id = :id")
                .param("id", UUID.fromString(equipment))
                .query(String.class)
                .optional()
                .orElse(null);
    }

    private UUID replacedBy(String equipment) {
        return jdbc.sql("SELECT replaced_by_equipment_id FROM equipment.equipment WHERE id = :id")
                .param("id", UUID.fromString(equipment))
                .query(UUID.class)
                .optional()
                .orElse(null);
    }

    private UUID project() {
        return jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, created_by)
                        VALUES (:code, '반품 시험', uuidv7()) RETURNING id
                        """).param("code", newCode("R-")).query(UUID.class).single();
    }

    private UUID document(String tradeType, String status) {
        return jdbc.sql("""
                        INSERT INTO project.trade_documents
                            (project_id, trade_type, partner_id, document_no, document_date, status, created_by)
                        VALUES (:project, :type, :partner, :no, CURRENT_DATE, :status, uuidv7()) RETURNING id
                        """)
                .param("project", project())
                .param("type", tradeType)
                .param("partner", fixtures.partner())
                .param("no", newCode("RD-"))
                .param("status", status)
                .query(UUID.class)
                .single();
    }

    private UUID line(UUID document, UUID product, int quantity) {
        return jdbc.sql("""
                        INSERT INTO project.trade_lines (document_id, line_no, product_id, quantity, route, created_by)
                        VALUES (:document, 1, :product, :quantity, 'WAREHOUSE', uuidv7()) RETURNING id
                        """)
                .param("document", document)
                .param("product", product)
                .param("quantity", quantity)
                .query(UUID.class)
                .single();
    }

    private UUID partnerOf(UUID document) {
        return jdbc.sql("SELECT partner_id FROM project.trade_documents WHERE id = :id")
                .param("id", document)
                .query(UUID.class)
                .single();
    }

    private UUID projectOf(UUID document) {
        return jdbc.sql("SELECT project_id FROM project.trade_documents WHERE id = :id")
                .param("id", document)
                .query(UUID.class)
                .single();
    }

    private int fulfilled(UUID line) {
        return jdbc.sql("SELECT fulfilled_quantity FROM project.trade_lines WHERE id = :id")
                .param("id", line)
                .query(Integer.class)
                .single();
    }

    private int quantity(UUID line) {
        return jdbc.sql("SELECT quantity FROM project.trade_lines WHERE id = :id")
                .param("id", line)
                .query(Integer.class)
                .single();
    }

    private int returned(String deliveryLine) {
        return jdbc.sql("SELECT returned_quantity FROM delivery.delivery_lines WHERE id = :id")
                .param("id", UUID.fromString(deliveryLine))
                .query(Integer.class)
                .single();
    }

    private String status(UUID document) {
        return jdbc.sql("SELECT status FROM project.trade_documents WHERE id = :id")
                .param("id", document)
                .query(String.class)
                .single();
    }
}
