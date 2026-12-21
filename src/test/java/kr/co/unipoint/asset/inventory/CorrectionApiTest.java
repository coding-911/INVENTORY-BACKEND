package kr.co.unipoint.asset.inventory;

import static kr.co.unipoint.asset.support.StockFixtures.newCode;
import static kr.co.unipoint.asset.support.StockFixtures.read;
import static kr.co.unipoint.asset.support.StockFixtures.today;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.util.List;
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

/**
 * 처리 정정 (API 목록 "초기 재고 정정", "위치 옮기기 정정", "검수 판정 정정", "발주 입고 정정", "창고 출고 정정", 재고 원장 처리 규칙 2절·10절, INV-10·11).
 * 원래 묶음의 남은 줄을 모두 취소하고 같은 트랜잭션에서 원래 유형으로 다시 기록한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CorrectionApiTest {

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
    UUID other;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        adjuster = logins.loginWithPermissions("STOCK_ADJUST", "STOCK_OPERATE");
        operator = logins.loginWithPermissions("STOCK_OPERATE");
        location = fixtures.internalLocation();
        other = fixtures.internalLocation();
    }

    @Test
    void INV11_옮기기를_정정하면_원래_줄을_모두_취소하고_원래_유형으로_다시_기록한다() {
        UUID product = fixtures.product(false);
        UUID third = fixtures.internalLocation();
        fixtures.open(adjuster, product, location, 10, null);
        String transfer =
                read(fixtures.transfer(operator, today().minusDays(1), product, location, other, 4, null), "$.data.id");

        MvcTestResult result =
                fixtures.post(operator, "/api/v1/inventory/transfer/%s/correction".formatted(transfer), """
                {"reason":"위치 잘못 넣음","businessDate":"%s","lines":[{"productId":"%s","fromLocationId":"%s",
                 "toLocationId":"%s","stockCondition":"AVAILABLE","quantity":3}]}
                """.formatted(
                                today().minusDays(1), product, location, third));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.reversal.transactionType")
                .isEqualTo("REVERSAL");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.reversal.relatedTransactionId")
                .isEqualTo(transfer);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.reversal.lines.length()")
                .isEqualTo(2);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.correction.transactionType")
                .isEqualTo("TRANSFER");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.correction.relatedTransactionId")
                .isEqualTo(transfer);
        assertThat(result).bodyJson().extractingPath("$.data.correction.reason").isEqualTo("위치 잘못 넣음");
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(7);
        assertThat(fixtures.balance(product, other, "AVAILABLE")).isZero();
        assertThat(fixtures.balance(product, third, "AVAILABLE")).isEqualTo(3);
        assertThat(fixtures.get(operator, "/api/v1/inventory/stock-transaction/{id}", transfer))
                .bodyJson()
                .extractingPath("$.data.reversedBy.length()")
                .isEqualTo(2);
    }

    @Test
    void 정정한_원래_묶음과_그때_생긴_취소_묶음은_다시_기록한_처리를_가리킨다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 10, null);
        String transfer = read(fixtures.transfer(operator, today(), product, location, other, 4, null), "$.data.id");
        MvcTestResult corrected =
                fixtures.post(operator, "/api/v1/inventory/transfer/%s/correction".formatted(transfer), """
                {"reason":"수량 잘못 넣음","businessDate":"%s","lines":[{"productId":"%s","fromLocationId":"%s",
                 "toLocationId":"%s","stockCondition":"AVAILABLE","quantity":3}]}
                """.formatted(
                                today(), product, location, other));
        assertThat(corrected).hasStatus(HttpStatus.CREATED);
        String correction = read(corrected, "$.data.correction.id");
        String correctionNo = read(corrected, "$.data.correction.transactionNo");
        String reversal = read(corrected, "$.data.reversal.id");

        MvcTestResult original = fixtures.get(operator, "/api/v1/inventory/stock-transaction/{id}", transfer);
        assertThat(original)
                .bodyJson()
                .extractingPath("$.data.correctedBy.transactionId")
                .isEqualTo(correction);
        assertThat(original)
                .bodyJson()
                .extractingPath("$.data.correctedBy.transactionNo")
                .isEqualTo(correctionNo);
        assertThat(fixtures.get(operator, "/api/v1/inventory/stock-transaction/{id}", reversal))
                .bodyJson()
                .extractingPath("$.data.correctedBy.transactionId")
                .isEqualTo(correction);
        assertThat(fixtures.get(operator, "/api/v1/inventory/stock-transaction/{id}", correction))
                .bodyJson()
                .extractingPath("$.data.correctedBy")
                .isNull();

        // 목록은 원래 묶음에만 싣는다
        MvcTestResult list =
                fixtures.get(operator, "/api/v1/inventory/stock-transaction?productId={p}&size=200", product);
        assertThat(list)
                .bodyJson()
                .extractingPath("$.data.items[?(@.id=='%s')].correctedBy.transactionId".formatted(transfer))
                .asArray()
                .containsExactly(correction);
        assertThat(list)
                .bodyJson()
                .extractingPath("$.data.items[?(@.correctedBy != null)].id")
                .asArray()
                .containsExactly(transfer);
        MvcTestResult lines =
                fixtures.get(operator, "/api/v1/inventory/stock-transaction/line?productId={p}&size=200", product);
        assertThat(lines)
                .bodyJson()
                .extractingPath("$.data.items[?(@.correctedByTransactionId != null)].transaction.id")
                .asArray()
                .containsOnly(transfer);
        assertThat(lines)
                .bodyJson()
                .extractingPath("$.data.items[?(@.transaction.id=='%s')].correctedByTransactionId".formatted(transfer))
                .asArray()
                .containsOnly(correction);
    }

    @Test
    void 그냥_취소한_묶음과_정정_전에_일부만_취소한_묶음은_정정한_처리를_가리키지_않는다() {
        UUID product = fixtures.product(true);
        String first = newCode("SN");
        String second = newCode("SN");
        MvcTestResult opened = fixtures.open(adjuster, product, location, 2, """
                [{"serialNo":"%s"},{"serialNo":"%s"}]""".formatted(first, second));
        String opening = read(opened, "$.data.id");
        MvcTestResult partial = fixtures.post(
                adjuster,
                "/api/v1/inventory/stock-transaction/%s/reversal".formatted(opening),
                "{\"reason\":\"잘못 넣음\",\"lineIds\":[\"%s\"]}".formatted((String) read(opened, "$.data.lines[1].id")));
        assertThat(partial).hasStatus(HttpStatus.CREATED);
        String partialReversal = read(partial, "$.data.id");

        assertThat(fixtures.get(adjuster, "/api/v1/inventory/stock-transaction/{id}", opening))
                .bodyJson()
                .extractingPath("$.data.correctedBy")
                .isNull();

        MvcTestResult corrected =
                fixtures.post(adjuster, "/api/v1/inventory/opening/%s/correction".formatted(opening), """
                {"reason":"위치 잘못 넣음","businessDate":"%s","lines":[{"productId":"%s","locationId":"%s",
                 "stockCondition":"AVAILABLE","quantity":1,"serials":[{"serialNo":"%s"}]}]}
                """.formatted(
                                fixtures.cutover(), product, other, first));
        assertThat(corrected).hasStatus(HttpStatus.CREATED);

        assertThat(fixtures.get(adjuster, "/api/v1/inventory/stock-transaction/{id}", partialReversal))
                .bodyJson()
                .extractingPath("$.data.correctedBy")
                .isNull();
        assertThat(fixtures.get(adjuster, "/api/v1/inventory/stock-transaction/{id}", opening))
                .bodyJson()
                .extractingPath("$.data.correctedBy.transactionId")
                .isEqualTo(read(corrected, "$.data.correction.id"));
    }

    @Test
    void 다시_기록이_막히면_취소도_저장하지_않는다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 5, null);
        String transfer = read(fixtures.transfer(operator, today(), product, location, other, 2, null), "$.data.id");

        MvcTestResult result =
                fixtures.post(operator, "/api/v1/inventory/transfer/%s/correction".formatted(transfer), """
                {"reason":"수량 잘못 넣음","businessDate":"%s","lines":[{"productId":"%s","fromLocationId":"%s",
                 "toLocationId":"%s","stockCondition":"AVAILABLE","quantity":9}]}
                """.formatted(
                                today(), product, location, other));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("STOCK_INSUFFICIENT");
        assertThat(fixtures.balance(product, other, "AVAILABLE")).isEqualTo(2);
        assertThat(fixtures.get(operator, "/api/v1/inventory/stock-transaction/{id}", transfer))
                .bodyJson()
                .extractingPath("$.data.reversedBy.length()")
                .isEqualTo(0);
    }

    @Test
    void INV17_시리얼_입고를_정정하면_같은_시리얼은_원래_장비를_이어_쓰고_빠진_장비만_입고_취소한다() {
        UUID product = fixtures.product(true);
        UUID document = document("PURCHASE");
        UUID line = line(document, product, 2);
        String kept = newCode("SN");
        String dropped = newCode("SN");
        String added = newCode("SN");
        String receipt = read(
                fixtures.post(operator, "/api/v1/delivery/receipt", """
                {"businessDate":"%s","tradeDocumentId":"%s","lines":[{"tradeLineId":"%s","locationId":"%s",
                 "quantity":2,"stockCondition":"AVAILABLE","serials":[{"serialNo":"%s"},{"serialNo":"%s"}]}]}
                """.formatted(
                                today(), document, line, location, kept, dropped)),
                "$.data.id");
        String keptEquipment = equipmentOf(product, kept);
        String droppedEquipment = equipmentOf(product, dropped);

        MvcTestResult result =
                fixtures.post(operator, "/api/v1/delivery/receipt/%s/correction".formatted(receipt), """
                {"reason":"시리얼 잘못 넣음","businessDate":"%s","tradeDocumentId":"%s","lines":[{"tradeLineId":"%s",
                 "locationId":"%s","quantity":2,"stockCondition":"AVAILABLE",
                 "serials":[{"serialNo":"%s"},{"serialNo":"%s"}]}]}
                """.formatted(
                                today(), document, line, other, kept, added));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.correction.transactionType")
                .isEqualTo("RECEIPT");
        assertThat(equipmentOf(product, kept)).isEqualTo(keptEquipment);
        assertThat(equipmentColumn(keptEquipment, "status")).isEqualTo("IN_STOCK");
        assertThat(equipmentColumn(keptEquipment, "current_location_id")).isEqualTo(other.toString());
        assertThat(eventTypes(keptEquipment)).containsExactly("RECEIPT", "REVERSAL", "RECEIPT");
        assertThat(equipmentColumn(droppedEquipment, "status")).isEqualTo("RECEIPT_CANCELLED");
        assertThat(equipmentColumn(equipmentOf(product, added), "current_location_id"))
                .isEqualTo(other.toString());
        assertThat(lineColumn(line, "fulfilled_quantity")).isEqualTo(2);
        assertThat(documentStatus(document)).isEqualTo("COMPLETED");

        // 입고 취소되지 않은 장비와는 여전히 겹칠 수 없다.
        MvcTestResult duplicate =
                fixtures.opening(adjuster, fixtures.cutover(), product, location, "AVAILABLE", 1, """
                [{"serialNo":"%s"}]""".formatted(kept));
        assertThat(duplicate).bodyJson().extractingPath("$.code").isEqualTo("SERIAL_DUPLICATE");
    }

    @Test
    void INV17_초기_재고_정정도_같은_시리얼은_원래_장비를_이어_쓴다() {
        UUID product = fixtures.product(true);
        String serial = newCode("SN");
        String opening = read(fixtures.open(adjuster, product, location, 1, """
                [{"serialNo":"%s"}]""".formatted(serial)), "$.data.id");
        String equipment = equipmentOf(product, serial);

        assertThat(fixtures.post(adjuster, "/api/v1/inventory/opening/%s/correction".formatted(opening), """
                        {"reason":"위치 잘못 넣음","businessDate":"%s","lines":[{"productId":"%s","locationId":"%s",
                         "stockCondition":"AVAILABLE","quantity":1,"serials":[{"serialNo":"%s"}]}]}
                        """.formatted(
                                fixtures.cutover(), product, other, serial)))
                .hasStatus(HttpStatus.CREATED);
        assertThat(equipmentOf(product, serial)).isEqualTo(equipment);
        assertThat(equipmentColumn(equipment, "current_location_id")).isEqualTo(other.toString());
        assertThat(eventTypes(equipment)).containsExactly("OPENING", "REVERSAL", "OPENING");
    }

    @Test
    void INV17_입고_취소한_시리얼은_다시_넣을_수_있다() {
        UUID product = fixtures.product(true);
        String serial = newCode("SN");
        String serials = """
                [{"serialNo":"%s"}]""".formatted(serial);
        String opening = read(fixtures.open(adjuster, product, location, 1, serials), "$.data.id");
        String cancelled = equipmentOf(product, serial);
        assertThat(fixtures.post(
                        adjuster,
                        "/api/v1/inventory/stock-transaction/%s/reversal".formatted(opening),
                        "{\"reason\":\"잘못 넣음\"}"))
                .hasStatus(HttpStatus.CREATED);

        fixtures.open(adjuster, product, location, 1, serials);

        assertThat(equipmentColumn(cancelled, "status")).isEqualTo("RECEIPT_CANCELLED");
        assertThat(equipmentOf(product, serial)).isNotEqualTo(cancelled);
    }

    @Test
    void 잔량이_마감된_품목의_입고는_취소로_되돌린_수량까지_다시_넣고_종결을_유지한다() {
        UUID product = fixtures.product(false);
        UUID document = document("PURCHASE");
        UUID line = line(document, product, 10);
        Cookie closer = logins.loginWithPermissions("STOCK_OPERATE", "CLOSING");
        String receipt = read(
                fixtures.post(closer, "/api/v1/delivery/receipt", """
                {"businessDate":"%s","tradeDocumentId":"%s","lines":[{"tradeLineId":"%s","locationId":"%s",
                 "quantity":7,"closeRemaining":true,"closeReason":"단종"}]}
                """.formatted(today(), document, line, location)),
                "$.data.id");
        String uri = "/api/v1/delivery/receipt/%s/correction".formatted(receipt);
        String body = """
                {"reason":"수량 잘못 넣음","businessDate":"%s","tradeDocumentId":"%s","lines":[{"tradeLineId":"%s",
                 "locationId":"%s","quantity":%d,"stockCondition":"AVAILABLE"}]}
                """;

        MvcTestResult tooMany = fixtures.post(operator, uri, body.formatted(today(), document, line, location, 8));
        assertThat(tooMany).bodyJson().extractingPath("$.code").isEqualTo("RECEIPT_EXCEEDS_REMAINING");
        assertThat(tooMany)
                .bodyJson()
                .extractingPath("$.data.details.remaining")
                .isEqualTo(7);

        assertThat(fixtures.post(operator, uri, body.formatted(today(), document, line, location, 6)))
                .hasStatus(HttpStatus.CREATED);
        assertThat(lineColumn(line, "fulfilled_quantity")).isEqualTo(6);
        assertThat(lineColumn(line, "closed_quantity")).isEqualTo(4);
        assertThat(documentStatus(document)).isEqualTo("COMPLETED");
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(6);
    }

    @Test
    void 출고를_정정하면_원래_납품_회차를_취소하고_새_회차로_다시_출고한다() {
        UUID product = fixtures.product(true);
        MvcTestResult opened =
                fixtures.open(adjuster, product, location, 2, """
                [{"serialNo":"%s"},{"serialNo":"%s"}]""".formatted(newCode("SN"), newCode("SN")));
        String first = read(opened, "$.data.lines[0].equipment.id");
        String second = read(opened, "$.data.lines[1].equipment.id");
        UUID document = document("SALES");
        UUID line = line(document, product, 2);
        MvcTestResult issued = fixtures.post(
                operator, "/api/v1/delivery/issue", """
                {"businessDate":"%s","tradeDocumentId":"%s","lines":[{"tradeLineId":"%s","locationId":"%s",
                 "quantity":2,"equipmentIds":["%s","%s"]}]}
                """.formatted(today(), document, line, location, first, second));
        String transaction = read(issued, "$.data.transaction.id");
        String delivery = read(issued, "$.data.delivery.id");

        MvcTestResult result =
                fixtures.post(operator, "/api/v1/delivery/issue/%s/correction".formatted(transaction), """
                {"reason":"한 대만 나감","businessDate":"%s","tradeDocumentId":"%s","lines":[{"tradeLineId":"%s",
                 "locationId":"%s","quantity":1,"equipmentIds":["%s"]}]}
                """.formatted(
                                today(), document, line, location, first));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.correction.relatedTransactionId")
                .isEqualTo(transaction);
        assertThat((String) read(result, "$.data.delivery.id")).isNotEqualTo(delivery);
        assertThat(deliveryStatus(delivery)).isEqualTo("CANCELLED");
        assertThat(equipmentColumn(first, "status")).isEqualTo("DELIVERED");
        assertThat(equipmentColumn(second, "status")).isEqualTo("IN_STOCK");
        assertThat(lineColumn(line, "fulfilled_quantity")).isEqualTo(1);
        assertThat(documentStatus(document)).isEqualTo("CONFIRMED");
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(1);
    }

    @Test
    void 초기_재고_정정은_재고_조정_권한이_있어야_하고_유형이_다르면_404() {
        UUID product = fixtures.product(false);
        String opening = read(fixtures.open(adjuster, product, location, 3, null), "$.data.id");
        String openingBody = """
                {"reason":"수량 잘못 넣음","businessDate":"%s","lines":[{"productId":"%s","locationId":"%s",
                 "stockCondition":"AVAILABLE","quantity":5}]}
                """.formatted(fixtures.cutover(), product, location);
        String uri = "/api/v1/inventory/opening/%s/correction".formatted(opening);

        assertThat(fixtures.post(operator, uri, openingBody)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.post(operator, "/api/v1/inventory/transfer/%s/correction".formatted(opening), """
                        {"reason":"x","businessDate":"%s","lines":[{"productId":"%s","fromLocationId":"%s",
                         "toLocationId":"%s","stockCondition":"AVAILABLE","quantity":1}]}
                        """.formatted(
                                today(), product, location, other)))
                .hasStatus(HttpStatus.NOT_FOUND);
        MvcTestResult noReason = fixtures.post(adjuster, uri, openingBody.replace("\"reason\":\"수량 잘못 넣음\",", ""));
        assertThat(noReason).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("reason");

        assertThat(fixtures.post(adjuster, uri, openingBody)).hasStatus(HttpStatus.CREATED);
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(5);
    }

    @Test
    void 검수_판정을_정정하면_판정을_되돌리고_다시_판정한다() {
        UUID product = fixtures.product(false);
        fixtures.opening(adjuster, fixtures.cutover(), product, location, "INSPECTION", 4, null);
        String judged = read(
                fixtures.post(
                        operator, "/api/v1/inventory/inspection-result", """
                {"businessDate":"%s","lines":[{"productId":"%s","locationId":"%s","fromCondition":"INSPECTION",
                 "toCondition":"DEFECTIVE","quantity":4}]}
                """.formatted(today(), product, location)),
                "$.data.id");

        MvcTestResult result = fixtures.post(
                operator, "/api/v1/inventory/inspection-result/%s/correction".formatted(judged), """
                {"reason":"판정 잘못 넣음","businessDate":"%s","lines":[{"productId":"%s","locationId":"%s",
                 "fromCondition":"INSPECTION","toCondition":"AVAILABLE","quantity":3}]}
                """.formatted(
                                today(), product, location));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(fixtures.balance(product, location, "DEFECTIVE")).isZero();
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(3);
        assertThat(fixtures.balance(product, location, "INSPECTION")).isEqualTo(1);
    }

    @Test
    void 같은_중복_요청_키로_다시_보내면_한_번만_정정한다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 5, null);
        String transfer = read(fixtures.transfer(operator, today(), product, location, other, 2, null), "$.data.id");
        UUID key = UUID.randomUUID();
        String uri = "/api/v1/inventory/transfer/%s/correction".formatted(transfer);
        String body = """
                {"reason":"수량 잘못 넣음","businessDate":"%s","lines":[{"productId":"%s","fromLocationId":"%s",
                 "toLocationId":"%s","stockCondition":"AVAILABLE","quantity":1}]}
                """.formatted(today(), product, location, other);

        MvcTestResult first = fixtures.post(operator, uri, key, body);
        MvcTestResult again = fixtures.post(operator, uri, key, body);

        assertThat(first).hasStatus(HttpStatus.CREATED);
        assertThat((String) read(again, "$.data.correction.id")).isEqualTo(read(first, "$.data.correction.id"));
        assertThat(fixtures.balance(product, other, "AVAILABLE")).isEqualTo(1);
    }

    private UUID document(String tradeType) {
        UUID project =
                jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, created_by)
                        VALUES (:code, '정정 시험', uuidv7()) RETURNING id
                        """).param("code", newCode("C-")).query(UUID.class).single();
        return jdbc.sql("""
                        INSERT INTO project.trade_documents
                            (project_id, trade_type, partner_id, document_no, document_date, status, created_by)
                        VALUES (:project, :type, :partner, :no, CURRENT_DATE, 'CONFIRMED', uuidv7()) RETURNING id
                        """)
                .param("project", project)
                .param("type", tradeType)
                .param("partner", fixtures.partner())
                .param("no", newCode("D-"))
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

    private int lineColumn(UUID line, String column) {
        return jdbc.sql("SELECT " + column + " FROM project.trade_lines WHERE id = :id")
                .param("id", line)
                .query(Integer.class)
                .single();
    }

    private String documentStatus(UUID document) {
        return jdbc.sql("SELECT status FROM project.trade_documents WHERE id = :id")
                .param("id", document)
                .query(String.class)
                .single();
    }

    private String deliveryStatus(String delivery) {
        return jdbc.sql("SELECT status FROM delivery.deliveries WHERE id = :id")
                .param("id", UUID.fromString(delivery))
                .query(String.class)
                .single();
    }

    /** 입고 취소되지 않은 장비. */
    private String equipmentOf(UUID product, String serial) {
        return jdbc.sql("""
                        SELECT id::text FROM equipment.equipment
                        WHERE product_id = :product AND serial_no = :serial AND status <> 'RECEIPT_CANCELLED'
                        """)
                .param("product", product)
                .param("serial", serial)
                .query(String.class)
                .single();
    }

    private List<String> eventTypes(String equipment) {
        return jdbc.sql("SELECT event_type FROM equipment.equipment_events WHERE equipment_id = :id ORDER BY id")
                .param("id", UUID.fromString(equipment))
                .query(String.class)
                .list();
    }

    private String equipmentColumn(String equipment, String column) {
        return jdbc.sql("SELECT " + column + "::text FROM equipment.equipment WHERE id = :id")
                .param("id", UUID.fromString(equipment))
                .query(String.class)
                .optional()
                .orElse(null);
    }
}
