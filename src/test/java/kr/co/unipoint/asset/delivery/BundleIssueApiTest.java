package kr.co.unipoint.asset.delivery;

import static kr.co.unipoint.asset.support.StockFixtures.newCode;
import static kr.co.unipoint.asset.support.StockFixtures.read;
import static kr.co.unipoint.asset.support.StockFixtures.today;
import static kr.co.unipoint.asset.support.TestLogins.xsrf;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** 구성 묶음 납품: 창고 출고 요청의 {@code bundle} (API 목록 "창고 출고", #90, INV-07). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class BundleIssueApiTest {

    private static final String ISSUE = "/api/v1/delivery/issue";

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    StockFixtures fixtures;
    Cookie adjuster;
    Cookie operator;
    Cookie manager;
    UUID location;
    UUID ups;
    UUID battery;
    UUID bundle;
    UUID document;
    UUID upsLine;
    UUID batteryLine;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        TestLogins logins = new TestLogins(mvc, jdbc, passwordEncoder);
        adjuster = logins.loginWithPermissions("STOCK_ADJUST");
        operator = logins.loginWithPermissions("STOCK_OPERATE");
        manager = logins.loginWithPermissions("MASTER_MANAGE");
        location = fixtures.internalLocation();
        ups = fixtures.product(false);
        battery = fixtures.product(false);
        fixtures.open(adjuster, ups, location, 10, null);
        fixtures.open(adjuster, battery, location, 40, null);
        bundle = bundle(ups, 1, battery, 4);
        document = document();
        upsLine = line(document, 1, ups, 3);
        batteryLine = line(document, 2, battery, 12);
    }

    @Test
    void 온전한_세트를_내면_회차에_묶음과_세트_수가_남고_부족이_아니다() {
        MvcTestResult result = issue(2, 2, 8);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.delivery.bundle.id")
                .isEqualTo(bundle.toString());
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.delivery.bundleSetQuantity")
                .isEqualTo(2);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.delivery.componentShortage")
                .isEqualTo(false);
        assertThat(result)
                .bodyJson()
                .extractingPath(
                        "$.data.delivery.bundleComponents[?(@.product.id == '%s')].quantityPerSet".formatted(battery))
                .asArray()
                .containsExactly(4);
        assertThat(fixtures.balance(battery, location, "AVAILABLE")).isEqualTo(32);
        String id = read(result, "$.data.delivery.id");
        MvcTestResult detail = fixtures.get(operator, "/api/v1/delivery/{id}", id);
        assertThat(detail).bodyJson().extractingPath("$.data.bundle.bundleCode").isNotNull();
    }

    @Test
    void 구성품을_줄여_내면_구성품_부족이고_덜_보낸_수량은_잔량으로_남는다() {
        MvcTestResult result = issue(2, 2, 5);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.delivery.componentShortage")
                .isEqualTo(true);
        assertThat(fulfilled(batteryLine)).isEqualTo(5);

        // 묶음 구성이 바뀌어도 지난 회차의 판단은 그대로다(#90).
        jdbc.sql("UPDATE product.bundle_components SET quantity_per_set = 1 WHERE bundle_id = :id")
                .param("id", bundle)
                .update();
        String id = read(result, "$.data.delivery.id");
        MvcTestResult detail = fixtures.get(operator, "/api/v1/delivery/{id}", id);
        assertThat(detail).bodyJson().extractingPath("$.data.componentShortage").isEqualTo(true);
    }

    @Test
    void 마지막_쪽보다_뒤의_납품_현황은_빈_목록이다() {
        String transactionId = read(issue(2, 2, 8), "$.data.delivery.transactionId");
        MvcTestResult pastLast =
                fixtures.get(operator, "/api/v1/delivery?transactionId={t}&page=9", UUID.fromString(transactionId));
        assertThat(pastLast).hasStatus(HttpStatus.OK);
        assertThat(pastLast).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(pastLast).bodyJson().extractingPath("$.data.items.length()").isEqualTo(0);
    }

    @Test
    void 정정은_원래_회차의_구성으로_검사해_묶음이_바뀌거나_사용_중지돼도_된다() {
        MvcTestResult issued = issue(2, 2, 5);
        String transactionId = read(issued, "$.data.delivery.transactionId");
        // 납품 뒤 배터리를 묶음에서 빼고, UPS 세트당 수량을 바꾸고, 묶음을 사용 중지한다.
        jdbc.sql("DELETE FROM product.bundle_components WHERE bundle_id = :id AND product_id = :battery")
                .param("id", bundle)
                .param("battery", battery)
                .update();
        jdbc.sql("UPDATE product.bundle_components SET quantity_per_set = 5 WHERE bundle_id = :id")
                .param("id", bundle)
                .update();
        fixtures.set("product.bundles", bundle, "is_active = false");

        MvcTestResult over = correct(transactionId, 2, 2, 9);
        assertThat(over).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(over).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("EXCEEDS_SET");

        MvcTestResult corrected = correct(transactionId, 2, 2, 8);
        assertThat(corrected).hasStatus(HttpStatus.CREATED);
        assertThat(corrected)
                .bodyJson()
                .extractingPath("$.data.delivery.componentShortage")
                .isEqualTo(false);
        assertThat(corrected)
                .bodyJson()
                .extractingPath(
                        "$.data.delivery.bundleComponents[?(@.product.id == '%s')].quantityPerSet".formatted(ups))
                .asArray()
                .containsExactly(1);
        assertThat(corrected)
                .bodyJson()
                .extractingPath(
                        "$.data.delivery.bundleComponents[?(@.product.id == '%s')].quantityPerSet".formatted(battery))
                .asArray()
                .containsExactly(4);
        assertThat(fulfilled(batteryLine)).isEqualTo(8);
    }

    @Test
    void 세트당_수량_곱하기_세트_수보다_많으면_400이고_아무것도_남지_않는다() {
        MvcTestResult result = issue(2, 2, 9);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
        assertThat(result).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("lines[1].quantity");
        assertThat(result).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("EXCEEDS_SET");
        assertThat(fixtures.balance(ups, location, "AVAILABLE")).isEqualTo(10);
        assertThat(fulfilled(upsLine)).isZero();
    }

    @Test
    void 묶음의_구성품이_아닌_품목과_사용_중지된_묶음은_400이다() {
        UUID cable = fixtures.product(false);
        fixtures.open(adjuster, cable, location, 5, null);
        UUID cableLine = line(document, 3, cable, 5);
        MvcTestResult other = fixtures.post(
                operator, ISSUE, """
                {"businessDate":"%s","tradeDocumentId":"%s","bundle":{"bundleId":"%s","setQuantity":1},
                 "lines":[{"tradeLineId":"%s","locationId":"%s","quantity":1},
                          {"tradeLineId":"%s","locationId":"%s","quantity":1}]}
                """.formatted(today(), document, bundle, upsLine, location, cableLine, location));
        assertThat(other).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(other).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("NOT_IN_BUNDLE");
        assertThat(other).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("lines[1].tradeLineId");

        fixtures.set("product.bundles", bundle, "is_active = false");
        MvcTestResult inactive = issue(1, 1, 4);
        assertThat(inactive).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(inactive).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("INACTIVE");
    }

    @Test
    void 납품에_쓴_묶음은_삭제할_수_없고_이력이_있다고_나온다() {
        assertThat(issue(1, 1, 4)).hasStatus(HttpStatus.CREATED);

        MvcTestResult detail = fixtures.get(manager, "/api/v1/product/bundle/{id}", bundle);
        assertThat(detail).bodyJson().extractingPath("$.data.hasHistory").isEqualTo(true);
        MvcTestResult deleted = mvc.delete()
                .uri("/api/v1/product/bundle/{id}", bundle)
                .cookie(manager)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0}")
                .exchange();
        assertThat(deleted).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(deleted).bodyJson().extractingPath("$.code").isEqualTo("BUNDLE_HAS_HISTORY");
    }

    private MvcTestResult issue(int sets, int upsQuantity, int batteryQuantity) {
        return fixtures.post(operator, ISSUE, """
                {"businessDate":"%s","tradeDocumentId":"%s","place":"현장","bundle":{"bundleId":"%s","setQuantity":%d},
                 "lines":[{"tradeLineId":"%s","locationId":"%s","quantity":%d},
                          {"tradeLineId":"%s","locationId":"%s","quantity":%d}]}
                """.formatted(
                        today(),
                        document,
                        bundle,
                        sets,
                        upsLine,
                        location,
                        upsQuantity,
                        batteryLine,
                        location,
                        batteryQuantity));
    }

    private MvcTestResult correct(String transactionId, int sets, int upsQuantity, int batteryQuantity) {
        return fixtures.post(operator, ISSUE + "/" + transactionId + "/correction", """
                {"reason":"수량 정정","businessDate":"%s","tradeDocumentId":"%s","bundle":{"bundleId":"%s","setQuantity":%d},
                 "lines":[{"tradeLineId":"%s","locationId":"%s","quantity":%d},
                          {"tradeLineId":"%s","locationId":"%s","quantity":%d}]}
                """.formatted(
                        today(),
                        document,
                        bundle,
                        sets,
                        upsLine,
                        location,
                        upsQuantity,
                        batteryLine,
                        location,
                        batteryQuantity));
    }

    private UUID bundle(UUID first, int firstPerSet, UUID second, int secondPerSet) {
        UUID id = jdbc.sql("""
                        INSERT INTO product.bundles (bundle_code, bundle_name, created_by)
                        VALUES (:code, '시험 세트', uuidv7()) RETURNING id
                        """).param("code", newCode("BD")).query(UUID.class).single();
        jdbc.sql("""
                        INSERT INTO product.bundle_components (bundle_id, product_id, quantity_per_set)
                        VALUES (:id, :first, :firstPerSet), (:id, :second, :secondPerSet)
                        """)
                .param("id", id)
                .param("first", first)
                .param("firstPerSet", firstPerSet)
                .param("second", second)
                .param("secondPerSet", secondPerSet)
                .update();
        return id;
    }

    private UUID document() {
        UUID project =
                jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, created_by)
                        VALUES (:code, '세트 출고 시험', uuidv7()) RETURNING id
                        """).param("code", newCode("BI-")).query(UUID.class).single();
        return jdbc.sql("""
                        INSERT INTO project.trade_documents
                            (project_id, trade_type, partner_id, document_no, document_date, status, created_by)
                        VALUES (:project, 'SALES', :partner, :no, CURRENT_DATE, 'CONFIRMED', uuidv7()) RETURNING id
                        """)
                .param("project", project)
                .param("partner", fixtures.partner())
                .param("no", newCode("SO-"))
                .query(UUID.class)
                .single();
    }

    private UUID line(UUID document, int lineNo, UUID product, int quantity) {
        return jdbc.sql("""
                        INSERT INTO project.trade_lines (document_id, line_no, product_id, quantity, route, created_by)
                        VALUES (:document, :lineNo, :product, :quantity, 'WAREHOUSE', uuidv7()) RETURNING id
                        """)
                .param("document", document)
                .param("lineNo", lineNo)
                .param("product", product)
                .param("quantity", quantity)
                .query(UUID.class)
                .single();
    }

    private int fulfilled(UUID line) {
        return jdbc.sql("SELECT fulfilled_quantity FROM project.trade_lines WHERE id = :id")
                .param("id", line)
                .query(Integer.class)
                .single();
    }
}
