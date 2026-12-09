package kr.co.unipoint.asset.inventory;

import static kr.co.unipoint.asset.support.StockFixtures.read;
import static kr.co.unipoint.asset.support.StockFixtures.today;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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

/** 위치 옮기기 (API 목록 "위치 옮기기", INV-03·14·15·16·21·22·48). {@code STOCK_OPERATE}, 중복 요청 키 필수. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TransferApiTest {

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
    void 나가는_줄과_들어오는_줄을_짝으로_만들고_재고를_옮긴다() {
        UUID product = fixtures.product(false);
        UUID from = fixtures.internalLocation();
        UUID to = fixtures.internalLocation();
        fixtures.open(adjuster, product, from, 5, null);

        MvcTestResult result = fixtures.transfer(operator, today(), product, from, to, 3, null);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.transactionType").isEqualTo("TRANSFER");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].quantityDelta")
                .isEqualTo(-3);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[1].quantityDelta")
                .isEqualTo(3);
        assertThat((String) read(result, "$.data.lines[0].pairId")).isEqualTo(read(result, "$.data.lines[1].pairId"));
        assertThat(fixtures.balance(product, from, "AVAILABLE")).isEqualTo(2);
        assertThat(fixtures.balance(product, to, "AVAILABLE")).isEqualTo(3);
    }

    @Test
    void 시리얼_장비는_장비마다_짝을_만들고_장비_위치와_이력이_바뀐다() {
        UUID product = fixtures.product(true);
        UUID from = fixtures.internalLocation();
        UUID to = fixtures.internalLocation();
        MvcTestResult opened = fixtures.open(adjuster, product, from, 2, serials(2));
        String first = read(opened, "$.data.lines[0].equipment.id");
        String second = read(opened, "$.data.lines[1].equipment.id");

        MvcTestResult result =
                fixtures.transfer(operator, today(), product, from, to, 2, "[\"%s\",\"%s\"]".formatted(first, second));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.lines.length()").isEqualTo(4);
        MvcTestResult equipment = fixtures.get(operator, "/api/v1/equipment/{id}", first);
        assertThat(equipment)
                .bodyJson()
                .extractingPath("$.data.currentLocation.id")
                .isEqualTo(to.toString());
        assertThat(equipment).bodyJson().extractingPath("$.data.lastEventDate").isEqualTo(today().toString());
        assertThat(equipment)
                .bodyJson()
                .extractingPath("$.data.events[1].eventType")
                .isEqualTo("TRANSFER");
        assertThat(equipment)
                .bodyJson()
                .extractingPath("$.data.events[1].fromLocation.id")
                .isEqualTo(from.toString());
        assertThat(equipment)
                .bodyJson()
                .extractingPath("$.data.events[1].fromStatus")
                .isEqualTo("IN_STOCK");
    }

    @Test
    void INV03_현재_재고보다_많이_옮길_수_없다() {
        UUID product = fixtures.product(false);
        UUID from = fixtures.internalLocation();
        fixtures.open(adjuster, product, from, 2, null);

        MvcTestResult result =
                fixtures.transfer(operator, today(), product, from, fixtures.internalLocation(), 3, null);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("STOCK_INSUFFICIENT");
        assertThat(result).bodyJson().extractingPath("$.data.invariant").isEqualTo("INV-03");
        assertThat(result).bodyJson().extractingPath("$.data.details.quantity").isEqualTo(2);
        assertThat(result).bodyJson().extractingPath("$.data.details.requested").isEqualTo(3);
        // 여러 줄 처리에서 어느 재고인지 알리게 제품·위치 이름을 붙인다
        String itemCode = jdbc.sql("SELECT item_code FROM product.products WHERE id = :id")
                .param("id", product)
                .query(String.class)
                .single();
        String locationCode = jdbc.sql("SELECT location_code FROM warehouse.locations WHERE id = :id")
                .param("id", from)
                .query(String.class)
                .single();
        assertThat(result).bodyJson().extractingPath("$.data.details.itemCode").isEqualTo(itemCode);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.details.locationCode")
                .isEqualTo(locationCode);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.details.productName")
                .isNotNull();
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.details.locationName")
                .isNotNull();
        assertThat(fixtures.balance(product, from, "AVAILABLE")).isEqualTo(2);
    }

    @Test
    void INV14_지난_날짜에_그날_재고가_음수가_되면_막는다() {
        UUID product = fixtures.product(false);
        UUID a = fixtures.internalLocation();
        UUID b = fixtures.internalLocation();
        fixtures.open(adjuster, product, a, 5, null);
        assertThat(fixtures.transfer(operator, today(), product, a, b, 5, null)).hasStatus(HttpStatus.CREATED);

        // b는 오늘 5가 됐지만 어제는 0이었다
        MvcTestResult result =
                fixtures.transfer(operator, today().minusDays(1), product, b, fixtures.internalLocation(), 3, null);

        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("STOCK_NEGATIVE_ON_PAST_DATE");
        assertThat(result).bodyJson().extractingPath("$.data.invariant").isEqualTo("INV-14");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.details.date")
                .isEqualTo(today().minusDays(1).toString());
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.details.locationCode")
                .isNotNull();
    }

    @Test
    void INV15_INV16_미래_날짜와_7일보다_지난_날짜는_막는다() {
        UUID product = fixtures.product(false);
        UUID from = fixtures.internalLocation();
        fixtures.open(adjuster, product, from, 1, null);
        UUID to = fixtures.internalLocation();

        assertThat(fixtures.transfer(operator, today().plusDays(1), product, from, to, 1, null))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("BUSINESS_DATE_FUTURE");
        assertThat(fixtures.transfer(operator, today().minusDays(8), product, from, to, 1, null))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("BUSINESS_DATE_TOO_OLD");

        Cookie corrector = logins.loginWithPermissions("STOCK_OPERATE", "RECORD_CORRECT");
        assertThat(fixtures.transfer(corrector, today().minusDays(8), product, from, to, 1, null))
                .hasStatus(HttpStatus.CREATED);
    }

    @Test
    void INV21_장비가_출발_위치에_없으면_옮길_수_없다() {
        UUID product = fixtures.product(true);
        MvcTestResult opened = fixtures.open(adjuster, product, fixtures.internalLocation(), 1, serials(1));
        String elsewhere = read(opened, "$.data.lines[0].equipment.id");
        UUID from = fixtures.internalLocation();
        fixtures.open(adjuster, product, from, 1, serials(1));

        MvcTestResult result = fixtures.transfer(
                operator, today(), product, from, fixtures.internalLocation(), 1, "[\"%s\"]".formatted(elsewhere));

        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("EQUIPMENT_STATE_INVALID");
        assertThat(result).bodyJson().extractingPath("$.data.invariant").isEqualTo("INV-21");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.details.equipmentIds[0]")
                .isEqualTo(elsewhere);
    }

    @Test
    void INV22_장비의_마지막_처리일보다_앞선_날짜로는_옮길_수_없다() {
        UUID product = fixtures.product(true);
        UUID a = fixtures.internalLocation();
        UUID b = fixtures.internalLocation();
        String moved = read(fixtures.open(adjuster, product, a, 1, serials(1)), "$.data.lines[0].equipment.id");
        fixtures.open(adjuster, product, b, 1, serials(1));
        assertThat(fixtures.transfer(operator, today(), product, a, b, 1, "[\"%s\"]".formatted(moved)))
                .hasStatus(HttpStatus.CREATED);

        // b에는 어제도 장비 하나가 있었으므로 재고는 맞지만, 옮긴 장비는 오늘 처리됐다
        MvcTestResult result =
                fixtures.transfer(operator, today().minusDays(1), product, b, a, 1, "[\"%s\"]".formatted(moved));

        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("EQUIPMENT_DATE_ORDER");
        assertThat(result).bodyJson().extractingPath("$.data.invariant").isEqualTo("INV-22");
    }

    @Test
    void 같은_위치나_자사_창고가_아닌_위치나_사용_중지된_도착_위치로는_옮길_수_없다() {
        UUID product = fixtures.product(false);
        UUID from = fixtures.internalLocation();
        fixtures.open(adjuster, product, from, 3, null);

        assertThat(fixtures.transfer(operator, today(), product, from, from, 1, null))
                .bodyJson()
                .extractingPath("$.data.errors[0].code")
                .isEqualTo("SAME_LOCATION");
        assertThat(fixtures.transfer(operator, today(), product, from, fixtures.externalLocation("REPAIR"), 1, null))
                .bodyJson()
                .extractingPath("$.data.errors[0].code")
                .isEqualTo("NOT_INTERNAL");
        UUID inactive = fixtures.internalLocation();
        fixtures.set("warehouse.locations", inactive, "is_active = false");
        assertThat(fixtures.transfer(operator, today(), product, from, inactive, 1, null))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("LOCATION_INACTIVE");
    }

    @Test
    void INV48_실사_중인_위치는_기록_정정_권한이_없으면_옮길_수_없다() {
        UUID product = fixtures.product(false);
        UUID from = fixtures.internalLocation();
        fixtures.open(adjuster, product, from, 2, null);
        String countNo = StockFixtures.newCode("SC-");
        UUID countId = jdbc.sql("""
                        INSERT INTO inventory.stock_counts (count_no, base_date, assignee_id, status, created_by)
                        VALUES (:no, :date, uuidv7(), 'IN_PROGRESS', uuidv7()) RETURNING id
                        """)
                .param("no", countNo)
                .param("date", today())
                .query(UUID.class)
                .single();
        jdbc.sql("INSERT INTO inventory.stock_count_scopes (count_id, location_id) VALUES (:id, :location)")
                .param("id", countId)
                .param("location", from)
                .update();
        try {
            MvcTestResult locked =
                    fixtures.transfer(operator, today(), product, from, fixtures.internalLocation(), 1, null);
            assertThat(locked).bodyJson().extractingPath("$.code").isEqualTo("STOCK_COUNT_LOCKED");
            assertThat(locked)
                    .bodyJson()
                    .extractingPath("$.data.details.countNos[0]")
                    .isEqualTo(countNo);

            Cookie corrector = logins.loginWithPermissions("STOCK_OPERATE", "RECORD_CORRECT");
            assertThat(fixtures.transfer(corrector, today(), product, from, fixtures.internalLocation(), 1, null))
                    .hasStatus(HttpStatus.CREATED);
        } finally {
            jdbc.sql("UPDATE inventory.stock_counts SET status = 'CANCELLED' WHERE id = :id")
                    .param("id", countId)
                    .update();
        }
    }

    @Test
    void INV03_동시에_옮겨도_재고가_음수가_되지_않는다() throws Exception {
        UUID product = fixtures.product(false);
        UUID from = fixtures.internalLocation();
        fixtures.open(adjuster, product, from, 5, null);
        UUID to1 = fixtures.internalLocation();
        UUID to2 = fixtures.internalLocation();
        CountDownLatch start = new CountDownLatch(1);

        List<Integer> statuses;
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<Integer> one = pool.submit(() -> {
                start.await();
                return fixtures.transfer(operator, today(), product, from, to1, 3, null)
                        .getResponse()
                        .getStatus();
            });
            Future<Integer> two = pool.submit(() -> {
                start.await();
                return fixtures.transfer(operator, today(), product, from, to2, 3, null)
                        .getResponse()
                        .getStatus();
            });
            start.countDown();
            statuses = List.of(one.get(), two.get());
        }

        assertThat(statuses).containsExactlyInAnyOrder(201, 400);
        assertThat(fixtures.balance(product, from, "AVAILABLE")).isEqualTo(2);
        assertThat(fixtures.balance(product, to1, "AVAILABLE") + fixtures.balance(product, to2, "AVAILABLE"))
                .isEqualTo(3);
    }

    @Test
    void 재고_처리_권한이_있어야_옮긴다() {
        assertThat(fixtures.transfer(
                        adjuster,
                        today(),
                        fixtures.product(false),
                        fixtures.internalLocation(),
                        fixtures.internalLocation(),
                        1,
                        null))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    private static String serials(int count) {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < count; i++) {
            json.append(i == 0 ? "" : ",")
                    .append("{\"serialNo\":\"")
                    .append(StockFixtures.newCode("SN"))
                    .append("\"}");
        }
        return json.append("]").toString();
    }
}
