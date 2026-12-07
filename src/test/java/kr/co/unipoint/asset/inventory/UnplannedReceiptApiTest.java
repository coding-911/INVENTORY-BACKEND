package kr.co.unipoint.asset.inventory;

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

/** 발주 없이 입고 (API 목록 "발주 없이 입고 (비정상 입고)", 재고 원장 처리 규칙 #9, INV-77). {@code STOCK_OPERATE}, 중복 요청 키 필수. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class UnplannedReceiptApiTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    StockFixtures fixtures;
    TestLogins logins;
    Cookie operator;
    UUID reviewer;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        operator = logins.loginWithPermissions("STOCK_OPERATE");
        fixtures.cutover();
        reviewer = logins.approver();
    }

    @Test
    void INV77_검수_대기로_넣고_확인_요청을_같이_만든다() {
        UUID product = fixtures.product(false);
        UUID location = fixtures.internalLocation();
        UUID partner = fixtures.partner();

        MvcTestResult result = receive(operator, partner, product, location, 3, "[]", "\"reason\":\"샘플 도착\"");

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.transaction.transactionType")
                .isEqualTo("UNPLANNED_RECEIPT");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.transaction.reasonCode")
                .isEqualTo("SAMPLE");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.transaction.reason")
                .isEqualTo("샘플 도착");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.transaction.referenceNo")
                .isEqualTo("PO-1");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.transaction.counterpartyPartner.id")
                .isEqualTo(partner.toString());
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.transaction.lines[0].stockCondition")
                .isEqualTo("INSPECTION");
        assertThat(fixtures.balance(product, location, "INSPECTION")).isEqualTo(3);

        UUID transactionId = UUID.fromString(read(result, "$.data.transaction.id"));
        UUID reviewId = UUID.fromString(read(result, "$.data.reviewRequestId"));
        String row = jdbc.sql("""
                        SELECT request_type || '/' || target_type || '/' || status FROM admin.review_requests
                        WHERE id = :id AND target_id = :target
                        """)
                .param("id", reviewId)
                .param("target", transactionId)
                .query(String.class)
                .single();
        assertThat(row).isEqualTo("UNPLANNED_RECEIPT/STOCK_TRANSACTION/PENDING");
        UUID assigned = jdbc.sql("SELECT reviewer_id FROM admin.review_requests WHERE id = :id")
                .param("id", reviewId)
                .query(UUID.class)
                .single();
        assertThat(assigned).isEqualTo(reviewer);
    }

    @Test
    void 시리얼_제품은_장비를_만든다() {
        UUID product = fixtures.product(true);
        UUID location = fixtures.internalLocation();
        String serial = StockFixtures.newCode("UR-");

        MvcTestResult result = receive(
                operator,
                fixtures.partner(),
                product,
                location,
                2,
                "[\"%s\",\"\"]".formatted(serial),
                "\"reason\":\"오배송\"");

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.transaction.lines[0].equipment.serialNo")
                .isEqualTo(serial);
        assertThat(fixtures.balance(product, location, "INSPECTION")).isEqualTo(2);
    }

    @Test
    void 관련_발주는_출처로만_남기고_발주_잔량과_취소에_영향이_없다() {
        UUID product = fixtures.product(false);
        UUID location = fixtures.internalLocation();
        UUID purchase = tradeDocument("PURCHASE", product);

        MvcTestResult result = fixtures.post(operator, "/api/v1/inventory/unplanned-receipt", """
                {"businessDate":"%s","counterpartyPartnerId":"%s","tradeDocumentId":"%s","reasonCode":"MIS_SHIPMENT",
                 "reason":"다른 모델 도착","reviewerId":"%s","lines":[{"productId":"%s","locationId":"%s","quantity":2}]}
                """.formatted(
                        today(), fixtures.partner(), purchase, reviewer, product, location));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.transaction.source.type")
                .isEqualTo("TRADE_DOCUMENT");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.transaction.source.id")
                .isEqualTo(purchase.toString());
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.transaction.lines[0].tradeLineId")
                .isNull();
        assertThat(fulfilled(purchase)).isZero();

        String transaction = read(result, "$.data.transaction.id");
        MvcTestResult reversal = fixtures.post(
                operator,
                "/api/v1/inventory/stock-transaction/%s/reversal".formatted(transaction),
                "{\"reason\":\"잘못 넣음\"}");
        assertThat(reversal).hasStatus(HttpStatus.CREATED);
        assertThat(fulfilled(purchase)).isZero();
        assertThat(fixtures.balance(product, location, "INSPECTION")).isZero();
    }

    @Test
    void 매입_선발주가_아니거나_없는_문서면_400() {
        UUID product = fixtures.product(false);
        UUID location = fixtures.internalLocation();

        for (UUID document : new UUID[] {tradeDocument("SALES", product), UUID.randomUUID()}) {
            MvcTestResult result = fixtures.post(operator, "/api/v1/inventory/unplanned-receipt", """
                    {"businessDate":"%s","counterpartyPartnerId":"%s","tradeDocumentId":"%s","reasonCode":"OTHER",
                     "reason":"확인","reviewerId":"%s","lines":[{"productId":"%s","locationId":"%s","quantity":1}]}
                    """.formatted(
                            today(), fixtures.partner(), document, reviewer, product, location));

            assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
            assertThat(result)
                    .bodyJson()
                    .extractingPath("$.data.errors[0].field")
                    .isEqualTo("tradeDocumentId");
        }
        assertThat(fixtures.balance(product, location, "INSPECTION")).isZero();
    }

    @Test
    void 사유가_없으면_400() {
        MvcTestResult result = receive(
                operator,
                fixtures.partner(),
                fixtures.product(false),
                fixtures.internalLocation(),
                1,
                "[]",
                "\"reason\":\" \"");

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("reason");
    }

    @Test
    void 없거나_사용_중지된_거래처면_400() {
        UUID product = fixtures.product(false);
        UUID location = fixtures.internalLocation();

        MvcTestResult missing = receive(operator, UUID.randomUUID(), product, location, 1, "[]", "\"reason\":\"샘플\"");
        UUID inactive = fixtures.partner();
        fixtures.set("partner.partners", inactive, "is_active = false");
        MvcTestResult stopped = receive(operator, inactive, product, location, 1, "[]", "\"reason\":\"샘플\"");

        assertThat(missing).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(missing).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("counterpartyPartnerId");
        assertThat(stopped).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(stopped).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("INACTIVE");
        assertThat(fixtures.balance(product, location, "INSPECTION")).isZero();
    }

    @Test
    void STOCK_OPERATE가_없으면_403() {
        Cookie viewer = logins.loginWithPermissions("APPROVE");

        MvcTestResult result = receive(
                viewer,
                fixtures.partner(),
                fixtures.product(false),
                fixtures.internalLocation(),
                1,
                "[]",
                "\"reason\":\"샘플\"");

        assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
    }

    /** 품목 하나(수량 5)인 확정 거래 문서. 거래처는 보낸 거래처와 다르다(막지 않는다). */
    private UUID tradeDocument(String tradeType, UUID product) {
        UUID project = jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, created_by)
                        VALUES (:code, :code, uuidv7()) RETURNING id
                        """)
                .param("code", StockFixtures.newCode("UP-"))
                .query(UUID.class)
                .single();
        UUID document = jdbc.sql("""
                        INSERT INTO project.trade_documents (project_id, trade_type, partner_id, document_date, status, created_by)
                        VALUES (:project, :type, :partner, CURRENT_DATE, 'CONFIRMED', uuidv7()) RETURNING id
                        """)
                .param("project", project)
                .param("type", tradeType)
                .param("partner", fixtures.partner())
                .query(UUID.class)
                .single();
        jdbc.sql("""
                        INSERT INTO project.trade_lines (document_id, line_no, product_id, quantity, created_by)
                        VALUES (:document, 1, :product, 5, uuidv7())
                        """).param("document", document).param("product", product).update();
        return document;
    }

    private int fulfilled(UUID document) {
        return jdbc.sql("SELECT fulfilled_quantity FROM project.trade_lines WHERE document_id = :id")
                .param("id", document)
                .query(Integer.class)
                .single();
    }

    private MvcTestResult receive(
            Cookie session, UUID partner, UUID product, UUID location, int quantity, String serials, String reason) {
        return fixtures.post(session, "/api/v1/inventory/unplanned-receipt", """
                {"businessDate":"%s","counterpartyPartnerId":"%s","referenceNo":"PO-1","reasonCode":"SAMPLE",%s,
                 "reviewerId":"%s","lines":[{"productId":"%s","locationId":"%s","quantity":%d,"serials":%s}]}
                """.formatted(
                        today(), partner, reason, reviewer, product, location, quantity, serials));
    }
}
