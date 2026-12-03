package kr.co.unipoint.asset.inventory;

import static kr.co.unipoint.asset.support.StockFixtures.read;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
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

/** 초기 재고 넣기 (API 목록 "초기 재고 넣기", INV-17·23·58·60·70). {@code STOCK_ADJUST}, 중복 요청 키 필수. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class OpeningApiTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    StockFixtures fixtures;
    Cookie adjuster;
    LocalDate cutover;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        adjuster = new TestLogins(mvc, jdbc, passwordEncoder).loginWithPermissions("STOCK_ADJUST");
        cutover = fixtures.cutover();
    }

    @Test
    void 일반_제품은_한_줄로_넣고_현재_재고가_는다() {
        UUID product = fixtures.product(false);
        UUID location = fixtures.internalLocation();

        MvcTestResult result = fixtures.open(adjuster, product, location, 7, null);

        assertThat(result).bodyJson().extractingPath("$.data.transactionType").isEqualTo("OPENING");
        assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo("POSTED");
        assertThat(result).bodyJson().extractingPath("$.data.businessDate").isEqualTo(cutover.toString());
        assertThat((String) read(result, "$.data.transactionNo"))
                .matches("ST-" + cutover.format(DateTimeFormatter.BASIC_ISO_DATE) + "-\\d{6}");
        assertThat(result).bodyJson().extractingPath("$.data.lines.length()").isEqualTo(1);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].quantityDelta")
                .isEqualTo(7);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].equipment")
                .isNull();
        assertThat(result).bodyJson().extractingPath("$.data.createdBy.name").isEqualTo("테스트");
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(7);
    }

    @Test
    void 시리얼_제품은_장비마다_한_줄이고_시리얼을_모르면_미확인_장비가_된다() {
        UUID product = fixtures.product(true);
        String serial = StockFixtures.newCode("SN");

        MvcTestResult result = fixtures.open(
                adjuster,
                product,
                fixtures.internalLocation(),
                2,
                "[{\"serialNo\":\"%s\"},{\"serialNo\":\" \"}]".formatted(serial));

        assertThat(result).bodyJson().extractingPath("$.data.lines.length()").isEqualTo(2);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].quantityDelta")
                .isEqualTo(1);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].equipment.serialNo")
                .isEqualTo(serial);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[1].equipment.serialNo")
                .isNull();
        String unknownId = read(result, "$.data.lines[1].equipment.id");
        MvcTestResult equipment = fixtures.get(adjuster, "/api/v1/equipment/{id}", unknownId);
        assertThat(equipment).bodyJson().extractingPath("$.data.serialStatus").isEqualTo("UNKNOWN");
        assertThat(equipment).bodyJson().extractingPath("$.data.status").isEqualTo("IN_STOCK");
        assertThat(equipment).bodyJson().extractingPath("$.data.originType").isEqualTo("LEDGER");
        assertThat(equipment)
                .bodyJson()
                .extractingPath("$.data.events[0].eventType")
                .isEqualTo("OPENING");
        assertThat(equipment)
                .bodyJson()
                .extractingPath("$.data.events[0].fromStatus")
                .isNull();
        assertThat(equipment)
                .bodyJson()
                .extractingPath("$.data.events[0].toStatus")
                .isEqualTo("IN_STOCK");
    }

    @Test
    void 수리처_위치는_수리_중_상태로만_넣는다() {
        UUID product = fixtures.product(false);
        UUID repair = fixtures.externalLocation("REPAIR");

        assertThat(fixtures.opening(adjuster, cutover, product, repair, "IN_REPAIR", 2, null))
                .hasStatus(HttpStatus.CREATED);
        MvcTestResult wrong = fixtures.opening(adjuster, cutover, product, repair, "AVAILABLE", 1, null);
        assertThat(wrong).bodyJson().extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
        assertThat(wrong).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("LOCATION_CONDITION");
        MvcTestResult internal =
                fixtures.opening(adjuster, cutover, product, fixtures.internalLocation(), "IN_REPAIR", 1, null);
        assertThat(internal).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("LOCATION_CONDITION");
    }

    @Test
    void INV58_기준일이_아닌_날짜로는_넣을_수_없다() {
        MvcTestResult result = fixtures.opening(
                adjuster,
                cutover.plusDays(1),
                fixtures.product(false),
                fixtures.internalLocation(),
                "AVAILABLE",
                1,
                null);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("OPENING_NOT_ALLOWED");
        assertThat(result).bodyJson().extractingPath("$.data.invariant").isEqualTo("INV-58");
    }

    @Test
    void INV60_타사_소유와_대여처_재고는_대차_기능_전에는_넣을_수_없다() {
        MvcTestResult thirdParty = fixtures.post(adjuster, "/api/v1/inventory/opening", """
                {"businessDate":"%s","lines":[{"productId":"%s","locationId":"%s","stockCondition":"AVAILABLE",
                 "ownerType":"THIRD_PARTY","ownerPartnerId":"%s","quantity":1}]}
                """.formatted(
                        cutover, fixtures.product(false), fixtures.internalLocation(), fixtures.partner()));
        assertThat(thirdParty).bodyJson().extractingPath("$.code").isEqualTo("OPENING_NOT_ALLOWED");
        assertThat(thirdParty).bodyJson().extractingPath("$.data.invariant").isEqualTo("INV-60");

        MvcTestResult loanOut = fixtures.opening(
                adjuster,
                cutover,
                fixtures.product(false),
                fixtures.externalLocation("LOAN_OUT"),
                "AVAILABLE",
                1,
                null);
        assertThat(loanOut).bodyJson().extractingPath("$.code").isEqualTo("OPENING_NOT_ALLOWED");
        assertThat(loanOut).bodyJson().extractingPath("$.data.invariant").isEqualTo("INV-60");
    }

    @Test
    void INV23_시리얼_제품은_수량만큼_시리얼을_넣어야_한다() {
        MvcTestResult result = fixtures.opening(
                adjuster,
                cutover,
                fixtures.product(true),
                fixtures.internalLocation(),
                "AVAILABLE",
                2,
                "[{\"serialNo\":\"%s\"}]".formatted(StockFixtures.newCode("SN")));

        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("SERIAL_COUNT_MISMATCH");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.details.serialCount")
                .isEqualTo(1);
    }

    @Test
    void INV17_같은_제품에_있는_시리얼이나_요청_안에서_겹치는_시리얼은_넣을_수_없다() {
        UUID product = fixtures.product(true);
        String serial = StockFixtures.newCode("SN");
        String one = "[{\"serialNo\":\"%s\"}]".formatted(serial);
        fixtures.open(adjuster, product, fixtures.internalLocation(), 1, one);

        MvcTestResult existing =
                fixtures.opening(adjuster, cutover, product, fixtures.internalLocation(), "AVAILABLE", 1, one);
        assertThat(existing).bodyJson().extractingPath("$.code").isEqualTo("SERIAL_DUPLICATE");
        assertThat(existing)
                .bodyJson()
                .extractingPath("$.data.details.serialNos[0]")
                .isEqualTo(serial);

        String twice = StockFixtures.newCode("SN");
        MvcTestResult inRequest = fixtures.opening(
                adjuster,
                cutover,
                product,
                fixtures.internalLocation(),
                "AVAILABLE",
                2,
                "[{\"serialNo\":\"%s\"},{\"serialNo\":\"%s\"}]".formatted(twice, twice));
        assertThat(inRequest).bodyJson().extractingPath("$.code").isEqualTo("SERIAL_DUPLICATE");

        // 다른 제품이면 같은 시리얼도 된다
        fixtures.open(adjuster, fixtures.product(true), fixtures.internalLocation(), 1, one);
    }

    @Test
    void INV70_사용_중지된_제품과_위치에는_넣을_수_없다() {
        UUID product = fixtures.product(false);
        fixtures.set("product.products", product, "is_active = false");
        MvcTestResult inactiveProduct =
                fixtures.opening(adjuster, cutover, product, fixtures.internalLocation(), "AVAILABLE", 1, null);
        assertThat(inactiveProduct).bodyJson().extractingPath("$.code").isEqualTo("PRODUCT_INACTIVE");

        UUID location = fixtures.internalLocation();
        fixtures.set("warehouse.locations", location, "is_active = false");
        MvcTestResult inactiveLocation =
                fixtures.opening(adjuster, cutover, fixtures.product(false), location, "AVAILABLE", 1, null);
        assertThat(inactiveLocation).bodyJson().extractingPath("$.code").isEqualTo("LOCATION_INACTIVE");
    }

    @Test
    void INV08_같은_키로_다시_보내면_한_번만_넣고_처음_응답을_돌려준다() {
        UUID product = fixtures.product(false);
        UUID location = fixtures.internalLocation();
        UUID key = UUID.randomUUID();
        String body = """
                {"businessDate":"%s","lines":[{"productId":"%s","locationId":"%s","stockCondition":"AVAILABLE","quantity":3}]}
                """.formatted(cutover, product, location);

        MvcTestResult first = fixtures.post(adjuster, "/api/v1/inventory/opening", key, body);
        MvcTestResult again = fixtures.post(adjuster, "/api/v1/inventory/opening", key, body);

        assertThat(again).hasStatus(HttpStatus.CREATED);
        assertThat((String) read(again, "$.data.id")).isEqualTo(read(first, "$.data.id"));
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(3);
    }

    @Test
    void 재고_조정_권한과_중복_요청_키가_있어야_한다() {
        Cookie operator = new TestLogins(mvc, jdbc, passwordEncoder).loginWithPermissions("STOCK_OPERATE");
        assertThat(fixtures.opening(
                        operator, cutover, fixtures.product(false), fixtures.internalLocation(), "AVAILABLE", 1, null))
                .hasStatus(HttpStatus.FORBIDDEN);

        MvcTestResult noKey = mvc.post()
                .uri("/api/v1/inventory/opening")
                .cookie(adjuster)
                .with(TestLogins.xsrf())
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content("{}")
                .exchange();
        assertThat(noKey).hasStatus(HttpStatus.BAD_REQUEST);
    }
}
