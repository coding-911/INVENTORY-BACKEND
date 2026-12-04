package kr.co.unipoint.asset.equipment;

import static kr.co.unipoint.asset.support.StockFixtures.newCode;
import static kr.co.unipoint.asset.support.StockFixtures.read;
import static kr.co.unipoint.asset.support.StockFixtures.today;
import static kr.co.unipoint.asset.support.TestLogins.xsrf;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 장비 시리얼·메모 수정, 기준일 이전 납품 장비 등록 (API 목록 "장비 시리얼·메모 수정", "기준일 이전 납품 장비 등록", 확정 사항 #50·#59·#60·#87,
 * INV-17·58·61·77).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class EquipmentChangeApiTest {

    private static final String PRE_CUTOVER = "/api/v1/equipment/pre-cutover-delivery";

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
    UUID reviewer;
    LocalDate cutover;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        adjuster = logins.loginWithPermissions("STOCK_ADJUST");
        operator = logins.loginWithPermissions("STOCK_OPERATE");
        cutover = fixtures.cutover();
        reviewer = logins.approver();
    }

    @Test
    void 미확인_시리얼을_채우면_확인된_시리얼이_되고_확인_요청은_생기지_않는다() {
        UUID id = inStock(null);
        String serial = newCode("SN");

        MvcTestResult result = patch(operator, id, "{\"serialNo\":\"%s\",\"version\":0}".formatted(serial));

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data.serialNo").isEqualTo(serial);
        assertThat(result).bodyJson().extractingPath("$.data.serialStatus").isEqualTo("CONFIRMED");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.events[1].eventType")
                .isEqualTo("SERIAL_CONFIRMED");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.events[1].newValue")
                .isEqualTo(serial);
        assertThat(pendingReviews(id)).isZero();
    }

    @Test
    void 확인된_시리얼을_바꾸면_사유와_승인자가_필요하고_사후_확인_요청이_하나만_생기며_승인자에게_알림이_간다() {
        String old = newCode("SN");
        UUID id = inStock(old);
        String serial = newCode("SN");

        MvcTestResult noReason = patch(operator, id, "{\"serialNo\":\"%s\",\"version\":0}".formatted(serial));
        assertThat(noReason).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(noReason).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("reason");

        MvcTestResult noReviewer =
                patch(operator, id, "{\"serialNo\":\"%s\",\"reason\":\"오타\",\"version\":0}".formatted(serial));
        assertThat(noReviewer).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(noReviewer)
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("reviewerId");
        MvcTestResult notApprover = patch(
                operator,
                id,
                "{\"serialNo\":\"%s\",\"reason\":\"오타\",\"reviewerId\":\"%s\",\"version\":0}"
                        .formatted(serial, logins.idOf(operator)));
        assertThat(notApprover)
                .bodyJson()
                .extractingPath("$.data.errors[0].code")
                .isEqualTo("NOT_APPROVER");

        MvcTestResult result = patch(operator, id, change(serial, "오타", 0));
        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.events[1].eventType")
                .isEqualTo("SERIAL_CORRECTED");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.events[1].oldValue")
                .isEqualTo(old);
        assertThat(result).bodyJson().extractingPath("$.data.events[1].note").isEqualTo("오타");
        assertThat(pendingReviews(id)).isEqualTo(1);
        assertThat(requestedNotifications(reviewer, id)).isEqualTo(1);

        // INV-77: 확인 전인 요청이 있으면 다시 고쳐도 새로 만들지 않는다
        MvcTestResult again = patch(operator, id, change(newCode("SN"), "다시", 1));
        assertThat(again).hasStatus(HttpStatus.OK);
        assertThat(pendingReviews(id)).isEqualTo(1);
        assertThat(requestedNotifications(reviewer, id)).isEqualTo(1);
    }

    @Test
    void INV17_다른_장비의_시리얼로_바꿀_수_없다() {
        String taken = newCode("SN");
        UUID product = fixtures.product(true);
        UUID location = fixtures.internalLocation();
        fixtures.open(adjuster, product, location, 2, "[{\"serialNo\":\"%s\"},{\"serialNo\":null}]".formatted(taken));
        UUID unknown = jdbc.sql("SELECT id FROM equipment.equipment WHERE product_id = :p AND serial_no IS NULL")
                .param("p", product)
                .query(UUID.class)
                .single();

        MvcTestResult result = patch(operator, unknown, "{\"serialNo\":\"%s\",\"version\":0}".formatted(taken));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("SERIAL_DUPLICATE");
    }

    @Test
    void 메모를_바꾸면_이전_새_값을_이력에_남긴다() {
        UUID id = inStock(newCode("SN"));

        MvcTestResult result = patch(operator, id, "{\"note\":\"전면 패널 긁힘\",\"version\":0}");

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data.note").isEqualTo("전면 패널 긁힘");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.events[1].eventType")
                .isEqualTo("NOTE_CHANGED");
        assertThat(result).bodyJson().extractingPath("$.data.version").isEqualTo(1);
        assertThat(pendingReviews(id)).isZero();
    }

    @Test
    void version이_다르면_409() {
        UUID id = inStock(newCode("SN"));

        assertThat(patch(operator, id, "{\"note\":\"메모\",\"version\":5}")).hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void 없는_장비는_404() {
        assertThat(patch(operator, UUID.randomUUID(), "{\"note\":\"메모\",\"version\":0}"))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void 재고_처리_권한이_있어야_고친다() {
        UUID id = inStock(newCode("SN"));

        assertThat(patch(adjuster, id, "{\"note\":\"메모\",\"version\":0}")).hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void 기준일_이전_납품_장비는_원장_없이_납품_완료로_만들고_매출_문서를_이력_출처로_남긴다() {
        UUID product = fixtures.product(true);
        UUID customer = fixtures.partner();
        UUID project = project();
        UUID sales = salesDocument(project);
        String serial = newCode("SN");

        MvcTestResult result = fixtures.post(adjuster, PRE_CUTOVER, """
                {"items":[
                 {"productId":"%s","serialNo":"%s","deliveredPartnerId":"%s","projectId":"%s","deliveredDate":"%s",
                  "salesDocumentId":"%s","note":"2023년 납품"},
                 {"productId":"%s","deliveredPartnerId":"%s","projectId":"%s","deliveredDate":"%s"}]}
                """.formatted(
                        product,
                        serial,
                        customer,
                        project,
                        cutover.minusYears(2),
                        sales,
                        product,
                        customer,
                        project,
                        cutover.minusDays(1)));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.length()").isEqualTo(2);
        assertThat(result).bodyJson().extractingPath("$.data[0].serialNo").isEqualTo(serial);
        assertThat(result).bodyJson().extractingPath("$.data[0].status").isEqualTo("DELIVERED");
        assertThat(result).bodyJson().extractingPath("$.data[0].originType").isEqualTo("PRE_CUTOVER_DELIVERY");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data[0].currentLocation")
                .isNull();
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data[0].deliveredPartner.id")
                .isEqualTo(customer.toString());
        assertThat(result).bodyJson().extractingPath("$.data[0].note").isEqualTo("2023년 납품");
        assertThat(result).bodyJson().extractingPath("$.data[1].serialStatus").isEqualTo("UNKNOWN");
        String id = read(result, "$.data[0].id");
        MvcTestResult detail = fixtures.get(adjuster, "/api/v1/equipment/{id}", id);
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.events[0].eventType")
                .isEqualTo("PRE_CUTOVER_DELIVERY");
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.events[0].source.id")
                .isEqualTo(sales.toString());
        assertThat(jdbc.sql("SELECT count(*) FROM inventory.ledger_entries WHERE equipment_id = :id")
                        .param("id", UUID.fromString(id))
                        .query(Integer.class)
                        .single())
                .isZero();
    }

    @Test
    void 납품일은_기준일보다_앞서야_한다() {
        MvcTestResult result = preCutover(fixtures.product(true), newCode("SN"), project(), cutover, null);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("items[0].deliveredDate");
    }

    @Test
    void 다른_프로젝트의_매출_문서는_연결할_수_없다() {
        UUID sales = salesDocument(project());

        MvcTestResult result =
                preCutover(fixtures.product(true), newCode("SN"), project(), cutover.minusDays(3), sales);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("items[0].salesDocumentId");
    }

    @Test
    void INV17_이미_있는_시리얼로는_등록할_수_없다() {
        UUID product = fixtures.product(true);
        String serial = newCode("SN");
        assertThat(preCutover(product, serial, project(), cutover.minusDays(3), null))
                .hasStatus(HttpStatus.CREATED);

        MvcTestResult result = preCutover(product, serial, project(), cutover.minusDays(3), null);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("SERIAL_DUPLICATE");
    }

    @Test
    void INV61_납품한_적이_있는_장비의_시리얼은_기록_정정_권한이_있어야_고친다() {
        UUID product = fixtures.product(true);
        MvcTestResult created = preCutover(product, newCode("SN"), project(), cutover.minusDays(3), null);
        String id = read(created, "$.data[0].id");
        String body = change(newCode("SN"), "오타", 0);

        MvcTestResult denied = patch(operator, UUID.fromString(id), body);
        assertThat(denied).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(denied).bodyJson().extractingPath("$.data.invariant").isEqualTo("INV-61");

        Cookie corrector = logins.loginWithPermissions("STOCK_OPERATE", "RECORD_CORRECT");
        assertThat(patch(corrector, UUID.fromString(id), body)).hasStatus(HttpStatus.OK);
        assertThat(pendingReviews(UUID.fromString(id))).isEqualTo(1);
    }

    @Test
    void INV61_납품한_장비라도_미확인_시리얼은_채울_수_있다() {
        MvcTestResult created = preCutover(fixtures.product(true), null, project(), cutover.minusDays(3), null);
        UUID id = UUID.fromString(read(created, "$.data[0].id"));

        assertThat(patch(operator, id, "{\"serialNo\":\"%s\",\"version\":0}".formatted(newCode("SN"))))
                .hasStatus(HttpStatus.OK);
    }

    @Test
    void 재고_조정_권한이_있어야_등록한다() {
        assertThat(fixtures.post(operator, PRE_CUTOVER, """
                        {"items":[{"productId":"%s","deliveredPartnerId":"%s","projectId":"%s","deliveredDate":"%s"}]}
                        """.formatted(
                                fixtures.product(true), fixtures.partner(), project(), cutover.minusDays(1))))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    /** 기준일에 자사 창고 정상 재고로 넣은 장비 하나. */
    private UUID inStock(String serial) {
        MvcTestResult opened = fixtures.open(
                adjuster,
                fixtures.product(true),
                fixtures.internalLocation(),
                1,
                serial == null ? "[{\"serialNo\":null}]" : "[{\"serialNo\":\"%s\"}]".formatted(serial));
        return UUID.fromString(read(opened, "$.data.lines[0].equipment.id"));
    }

    private MvcTestResult preCutover(UUID product, String serial, UUID project, LocalDate date, UUID sales) {
        return fixtures.post(adjuster, PRE_CUTOVER, """
                {"items":[{"productId":"%s","serialNo":%s,"deliveredPartnerId":"%s","projectId":"%s",
                 "deliveredDate":"%s","salesDocumentId":%s}]}
                """.formatted(
                        product,
                        serial == null ? "null" : "\"" + serial + "\"",
                        fixtures.partner(),
                        project,
                        date,
                        sales == null ? "null" : "\"" + sales + "\""));
    }

    private MvcTestResult patch(Cookie session, UUID id, String body) {
        return mvc.patch()
                .uri("/api/v1/equipment/{id}", id)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private UUID project() {
        return jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, created_by)
                        VALUES (:code, '예전 납품', uuidv7()) RETURNING id
                        """).param("code", newCode("E-")).query(UUID.class).single();
    }

    private UUID salesDocument(UUID project) {
        return jdbc.sql("""
                        INSERT INTO project.trade_documents
                            (project_id, trade_type, partner_id, document_date, status, created_by)
                        VALUES (:project, 'SALES', :partner, :date, 'CONFIRMED', uuidv7()) RETURNING id
                        """)
                .param("project", project)
                .param("partner", fixtures.partner())
                .param("date", today())
                .query(UUID.class)
                .single();
    }

    private String change(String serial, String reason, int version) {
        return "{\"serialNo\":\"%s\",\"reason\":\"%s\",\"reviewerId\":\"%s\",\"version\":%d}"
                .formatted(serial, reason, reviewer, version);
    }

    /** 그 장비의 시리얼 확인 요청을 알리는 승인자 알림 수. */
    private int requestedNotifications(UUID recipient, UUID equipmentId) {
        return jdbc.sql("""
                        SELECT count(*) FROM admin.notifications n
                        JOIN admin.review_requests r ON r.id = n.target_id
                        WHERE n.recipient_user_id = :recipient AND n.notification_type = 'REVIEW_REQUESTED'
                          AND r.target_id = :id
                        """)
                .param("recipient", recipient)
                .param("id", equipmentId)
                .query(Integer.class)
                .single();
    }

    private int pendingReviews(UUID equipmentId) {
        return jdbc.sql("""
                        SELECT count(*) FROM admin.review_requests
                        WHERE request_type = 'SERIAL_CHANGE' AND target_type = 'EQUIPMENT'
                          AND target_id = :id AND status = 'PENDING'
                        """).param("id", equipmentId).query(Integer.class).single();
    }
}
