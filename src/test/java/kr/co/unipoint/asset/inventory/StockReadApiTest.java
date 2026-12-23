package kr.co.unipoint.asset.inventory;

import static kr.co.unipoint.asset.support.StockFixtures.read;
import static kr.co.unipoint.asset.support.StockFixtures.today;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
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

/** 재고 목록, 처리 묶음 목록·상세, 장비 목록 (API 목록 "재고 목록", "처리 묶음 …", "장비 목록"). 로그인한 누구나. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class StockReadApiTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    StockFixtures fixtures;
    Cookie adjuster;
    Cookie viewer;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        TestLogins logins = new TestLogins(mvc, jdbc, passwordEncoder);
        adjuster = logins.loginWithPermissions("STOCK_ADJUST", "STOCK_OPERATE");
        viewer = logins.loginWithPermissions();
        fixtures.cutover();
    }

    @Test
    void 재고는_키마다_제품별_위치별로_볼_수_있다() {
        UUID product = fixtures.product(false);
        UUID a = fixtures.internalLocation();
        UUID b = fixtures.internalLocation();
        fixtures.open(adjuster, product, a, 4, null);
        fixtures.open(adjuster, product, b, 6, null);
        fixtures.transfer(adjuster, today(), product, a, b, 4, null);

        MvcTestResult rows = fixtures.get(viewer, "/api/v1/inventory/stock?productId={id}", product);
        assertThat(rows).hasStatus(HttpStatus.OK);
        assertThat(rows).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(rows)
                .bodyJson()
                .extractingPath("$.data.items[0].location.id")
                .isEqualTo(b.toString());
        assertThat(rows).bodyJson().extractingPath("$.data.items[0].quantity").isEqualTo(10);
        assertThat(rows)
                .bodyJson()
                .extractingPath("$.data.items[0].warehouse.warehouseCode")
                .isNotNull();
        assertThat(rows)
                .bodyJson()
                .extractingPath("$.data.items[0].conditionQuantities")
                .isNull();

        MvcTestResult withZero =
                fixtures.get(viewer, "/api/v1/inventory/stock?productId={id}&includeZero=true", product);
        assertThat(withZero).bodyJson().extractingPath("$.data.totalCount").isEqualTo(2);

        MvcTestResult byProduct =
                fixtures.get(viewer, "/api/v1/inventory/stock?productId={id}&groupBy=PRODUCT", product);
        assertThat(byProduct)
                .bodyJson()
                .extractingPath("$.data.items[0].quantity")
                .isEqualTo(10);
        assertThat(byProduct)
                .bodyJson()
                .extractingPath("$.data.items[0].location")
                .isNull();
        assertThat(byProduct)
                .bodyJson()
                .extractingPath("$.data.items[0].conditionQuantities.AVAILABLE")
                .isEqualTo(10);
        assertThat(byProduct)
                .bodyJson()
                .extractingPath("$.data.items[0].allocatedQuantity")
                .isEqualTo(0);
        assertThat(byProduct)
                .bodyJson()
                .extractingPath("$.data.items[0].allocatableQuantity")
                .isEqualTo(10);

        MvcTestResult byLocation = fixtures.get(viewer, "/api/v1/inventory/stock?locationId={id}&groupBy=LOCATION", b);
        assertThat(byLocation)
                .bodyJson()
                .extractingPath("$.data.items[0].location.id")
                .isEqualTo(b.toString());
        assertThat(byLocation)
                .bodyJson()
                .extractingPath("$.data.items[0].product")
                .isNull();
        assertThat(byLocation)
                .bodyJson()
                .extractingPath("$.data.items[0].quantity")
                .isEqualTo(10);

        assertThat(fixtures.get(viewer, "/api/v1/inventory/stock?sort=nothing"))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void 자사_창고만_보면_외부_위치_재고를_뺀다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, fixtures.internalLocation(), 3, null);
        // 외부 위치 재고는 원장 없이 넣고 끝나면 지운다(남으면 정합성 점검이 다른 테스트의 마감을 막는다).
        UUID external = jdbc.sql("""
                        INSERT INTO inventory.stock_balances (product_id, location_id, stock_condition, owner_type, quantity)
                        VALUES (:product, :location, 'IN_REPAIR', 'OWN', 2) RETURNING id
                        """)
                .param("product", product)
                .param("location", fixtures.externalLocation("REPAIR"))
                .query(UUID.class)
                .single();
        try {
            MvcTestResult all = fixtures.get(viewer, "/api/v1/inventory/stock?productId={id}&groupBy=PRODUCT", product);
            MvcTestResult internal = fixtures.get(
                    viewer, "/api/v1/inventory/stock?productId={id}&groupBy=PRODUCT&internalOnly=true", product);
            MvcTestResult rows =
                    fixtures.get(viewer, "/api/v1/inventory/stock?productId={id}&internalOnly=true", product);

            assertThat(all)
                    .bodyJson()
                    .extractingPath("$.data.items[0].quantity")
                    .isEqualTo(5);
            assertThat(internal)
                    .bodyJson()
                    .extractingPath("$.data.items[0].quantity")
                    .isEqualTo(3);
            assertThat(rows).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        } finally {
            jdbc.sql("DELETE FROM inventory.stock_balances WHERE id = :id")
                    .param("id", external)
                    .update();
        }
    }

    @Test
    void 창고별_재고는_창고마다_상태별로_더하고_빈_창고도_준다() {
        UUID a = fixtures.internalLocation();
        UUID empty = fixtures.internalLocation();
        UUID a2 = jdbc.sql("""
                        INSERT INTO warehouse.locations (location_code, location_name, location_type, warehouse_id, created_by)
                        SELECT location_code || '-2', location_name || '-2', 'INTERNAL', warehouse_id, created_by
                        FROM warehouse.locations WHERE id = :id RETURNING id
                        """).param("id", a).query(UUID.class).single();
        fixtures.open(adjuster, fixtures.product(false), a, 4, null);
        fixtures.open(adjuster, fixtures.product(false), a2, 6, null);

        MvcTestResult stocked =
                fixtures.get(viewer, "/api/v1/inventory/stock/warehouse?keyword={name}", warehouseName(a));
        assertThat(stocked).hasStatus(HttpStatus.OK);
        assertThat(stocked).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(stocked)
                .bodyJson()
                .extractingPath("$.data.items[0].warehouse.warehouseName")
                .isEqualTo(warehouseName(a));
        assertThat(stocked)
                .bodyJson()
                .extractingPath("$.data.items[0].isActive")
                .isEqualTo(true);
        assertThat(stocked)
                .bodyJson()
                .extractingPath("$.data.items[0].quantity")
                .isEqualTo(10);
        assertThat(stocked)
                .bodyJson()
                .extractingPath("$.data.items[0].conditionQuantities.AVAILABLE")
                .isEqualTo(10);
        assertThat(stocked)
                .bodyJson()
                .extractingPath("$.data.items[0].conditionQuantities.DEFECTIVE")
                .isEqualTo(0);

        MvcTestResult none =
                fixtures.get(viewer, "/api/v1/inventory/stock/warehouse?keyword={name}", warehouseName(empty));
        assertThat(none).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(none).bodyJson().extractingPath("$.data.items[0].quantity").isEqualTo(0);
        assertThat(none)
                .bodyJson()
                .extractingPath("$.data.items[0].conditionQuantities.AVAILABLE")
                .isEqualTo(0);

        // 수량으로 정렬하면 재고가 있는 창고가 빈 창고보다 앞에 온다
        MvcTestResult sorted = fixtures.get(viewer, "/api/v1/inventory/stock/warehouse?sort=quantity,desc&size=1");
        assertThat(sorted)
                .bodyJson()
                .extractingPath("$.data.items[0].quantity")
                .asNumber()
                .satisfies(q -> assertThat(q.longValue()).isGreaterThanOrEqualTo(10));
        assertThat(fixtures.get(viewer, "/api/v1/inventory/stock/warehouse?sort=nothing"))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void 처리_묶음은_조건으로_찾고_상세에서_줄을_본다() {
        UUID product = fixtures.product(true);
        UUID a = fixtures.internalLocation();
        String serial = StockFixtures.newCode("SN");
        MvcTestResult opened = fixtures.open(adjuster, product, a, 1, "[{\"serialNo\":\"%s\"}]".formatted(serial));
        String equipmentId = read(opened, "$.data.lines[0].equipment.id");
        MvcTestResult moved = fixtures.transfer(
                adjuster, today(), product, a, fixtures.internalLocation(), 1, "[\"%s\"]".formatted(equipmentId));

        MvcTestResult list = fixtures.get(viewer, "/api/v1/inventory/stock-transaction?equipmentId={id}", equipmentId);
        assertThat(list).hasStatus(HttpStatus.OK);
        assertThat(list).bodyJson().extractingPath("$.data.totalCount").isEqualTo(2);
        assertThat(list)
                .bodyJson()
                .extractingPath("$.data.items[0].transactionType")
                .isEqualTo("TRANSFER");
        assertThat(list).bodyJson().doesNotHavePath("$.data.items[0].lines");
        assertThat(list)
                .bodyJson()
                .extractingPath("$.data.items[0].reversedBy.length()")
                .isEqualTo(0);
        // 옮기기는 두 줄로 나가고 들어온 수량이 같다
        assertThat(list)
                .bodyJson()
                .extractingPath("$.data.items[0].quantity.lineCount")
                .isEqualTo(2);
        assertThat(list)
                .bodyJson()
                .extractingPath("$.data.items[0].quantity.increase")
                .isEqualTo(1);
        assertThat(list)
                .bodyJson()
                .extractingPath("$.data.items[0].quantity.decrease")
                .isEqualTo(1);

        MvcTestResult filtered = fixtures.get(
                viewer, "/api/v1/inventory/stock-transaction?productId={id}&transactionType=OPENING", product);
        assertThat(filtered).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);

        String transferId = read(moved, "$.data.id");
        MvcTestResult detail = fixtures.get(viewer, "/api/v1/inventory/stock-transaction/{id}", transferId);
        assertThat(detail).bodyJson().extractingPath("$.data.lines.length()").isEqualTo(2);
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.lines[0].equipment.serialNo")
                .isEqualTo(serial);
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.lines[0].itemCodeSnapshot")
                .isNotNull();

        assertThat(fixtures.get(viewer, "/api/v1/inventory/stock-transaction/{id}", UUID.randomUUID()))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void 같은_날_처리는_날짜_정렬과_같은_방향으로_처리한_때_순서다() {
        UUID product = fixtures.product(false);
        UUID a = fixtures.internalLocation();
        UUID b = fixtures.internalLocation();
        fixtures.open(adjuster, product, a, 5, "[]");
        String first = read(fixtures.transfer(adjuster, today(), product, a, b, 1, "[]"), "$.data.transactionNo");
        String second = read(fixtures.transfer(adjuster, today(), product, a, b, 1, "[]"), "$.data.transactionNo");
        String list = "/api/v1/inventory/stock-transaction?productId={p}&transactionType=TRANSFER";
        String lines = "/api/v1/inventory/stock-transaction/line?productId={p}&transactionType=TRANSFER";

        for (String newestFirst : new String[] {"", "&sort=businessDate,desc"}) {
            assertThat(fixtures.get(viewer, list + newestFirst, product))
                    .bodyJson()
                    .extractingPath("$.data.items[*].transactionNo")
                    .isEqualTo(List.of(second, first));
            assertThat(fixtures.get(viewer, lines + newestFirst, product))
                    .bodyJson()
                    .extractingPath("$.data.items[*].transaction.transactionNo")
                    .isEqualTo(List.of(second, second, first, first));
        }
        assertThat(fixtures.get(viewer, list + "&sort=businessDate,asc", product))
                .bodyJson()
                .extractingPath("$.data.items[*].transactionNo")
                .isEqualTo(List.of(first, second));
    }

    @Test
    void 처리_줄_목록은_줄마다_한_행이고_묶음_번호와_시리얼을_함께_준다() {
        UUID product = fixtures.product(true);
        UUID a = fixtures.internalLocation();
        UUID b = fixtures.internalLocation();
        String serial = StockFixtures.newCode("SN");
        MvcTestResult opened = fixtures.open(adjuster, product, a, 1, "[{\"serialNo\":\"%s\"}]".formatted(serial));
        String equipmentId = read(opened, "$.data.lines[0].equipment.id");
        MvcTestResult moved = fixtures.transfer(adjuster, today(), product, a, b, 1, "[\"%s\"]".formatted(equipmentId));

        MvcTestResult lines = fixtures.get(viewer, "/api/v1/inventory/stock-transaction/line?productId={id}", product);
        assertThat(lines).hasStatus(HttpStatus.OK);
        assertThat(lines).bodyJson().extractingPath("$.data.totalCount").isEqualTo(3);
        // 최신 날짜 먼저, 같은 묶음은 줄 번호 순서
        assertThat(lines)
                .bodyJson()
                .extractingPath("$.data.items[0].transaction.transactionType")
                .isEqualTo("TRANSFER");
        assertThat(lines)
                .bodyJson()
                .extractingPath("$.data.items[0].transaction.transactionNo")
                .isEqualTo(read(moved, "$.data.transactionNo"));
        assertThat(lines)
                .bodyJson()
                .extractingPath("$.data.items[0].line.lineNo")
                .isEqualTo(1);
        assertThat(lines)
                .bodyJson()
                .extractingPath("$.data.items[0].line.quantityDelta")
                .isEqualTo(-1);
        assertThat(lines)
                .bodyJson()
                .extractingPath("$.data.items[0].line.equipment.serialNo")
                .isEqualTo(serial);
        assertThat(lines)
                .bodyJson()
                .extractingPath("$.data.items[0].reversedByTransactionId")
                .isNull();
        assertThat(lines)
                .bodyJson()
                .extractingPath("$.data.items[2].transaction.transactionType")
                .isEqualTo("OPENING");

        // 위치 조건은 그 줄 자체에 건다
        MvcTestResult atB = fixtures.get(
                viewer, "/api/v1/inventory/stock-transaction/line?productId={p}&locationId={l}", product, b);
        assertThat(atB).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(atB)
                .bodyJson()
                .extractingPath("$.data.items[0].line.quantityDelta")
                .isEqualTo(1);

        assertThat(fixtures.get(viewer, "/api/v1/inventory/stock-transaction/line?sort=nothing"))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void 장비는_시리얼_일부와_상태로_찾고_시리얼은_3자부터_받는다() {
        UUID product = fixtures.product(true);
        UUID location = fixtures.internalLocation();
        String serial = StockFixtures.newCode("FIND");
        fixtures.open(
                adjuster,
                product,
                location,
                2,
                "[{\"serialNo\":\"%s\"},{\"serialNo\":\"%s\"}]".formatted(serial, StockFixtures.newCode("SN")));

        MvcTestResult bySerial = fixtures.get(
                viewer,
                "/api/v1/equipment?serialNo={s}",
                serial.substring(2, 10).toLowerCase());
        assertThat(bySerial).hasStatus(HttpStatus.OK);
        assertThat(bySerial).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(bySerial)
                .bodyJson()
                .extractingPath("$.data.items[0].serialNo")
                .isEqualTo(serial);
        assertThat(bySerial).bodyJson().doesNotHavePath("$.data.items[0].events");

        MvcTestResult tooShort = fixtures.get(viewer, "/api/v1/equipment?serialNo={s}", serial.substring(2, 4));
        assertThat(tooShort).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(tooShort).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("serialNo");
        assertThat(tooShort).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("SIZE");
        assertThat(bySerial)
                .bodyJson()
                .extractingPath("$.data.items[0].currentLocation.locationType")
                .isEqualTo("INTERNAL");

        MvcTestResult byLocation =
                fixtures.get(viewer, "/api/v1/equipment?locationId={l}&status=IN_STOCK&status=DEFECTIVE", location);
        assertThat(byLocation).bodyJson().extractingPath("$.data.totalCount").isEqualTo(2);

        assertThat(fixtures.get(viewer, "/api/v1/equipment/{id}", UUID.randomUUID()))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void 재고_내보내기는_목록과_같은_조건으로_보기마다_화면_열을_준다() {
        UUID product = fixtures.product(false);
        UUID location = fixtures.internalLocation();
        fixtures.open(adjuster, product, location, 4, null);
        String code = itemCode(product);
        String place = locationCode(location);
        String warehouse = warehouseName(location);

        MvcTestResult byProduct =
                fixtures.get(viewer, "/api/v1/inventory/stock/export?productId={id}&groupBy=PRODUCT", product);
        assertThat(byProduct.getResponse().getHeader("Content-Disposition"))
                .contains(URLEncoder.encode("재고_제품별_" + today() + ".csv", StandardCharsets.UTF_8));
        assertThat(StockFixtures.csvLines(byProduct))
                .containsExactly(
                        "Item Code,제품명,단위,배정,배정 가능,정상,검수 대기,불량,수리 중,합계",
                        "%s,재고 %s,EA,0,4,4,0,0,0,4".formatted(code, code));

        assertThat(StockFixtures.csvLines(fixtures.get(
                        viewer, "/api/v1/inventory/stock/export?locationId={id}&groupBy=LOCATION", location)))
                .containsExactly(
                        "위치,위치 이름,창고,정상,검수 대기,불량,수리 중,합계", "%s,%s,%s,4,0,0,0,4".formatted(place, place, warehouse));

        assertThat(StockFixtures.csvLines(
                        fixtures.get(viewer, "/api/v1/inventory/stock/export?productId={id}", product)))
                .containsExactly(
                        "Item Code,제품명,단위,위치,위치 이름,창고,상태,소유,수량",
                        "%s,재고 %s,EA,%s,%s,%s,정상,자사,4".formatted(code, code, place, place, warehouse));

        // 조건에 맞는 줄이 없으면 머리 줄만
        assertThat(StockFixtures.csvLines(fixtures.get(
                        viewer, "/api/v1/inventory/stock/export?productId={id}&stockCondition=DEFECTIVE", product)))
                .hasSize(1);
        assertThat(fixtures.get(viewer, "/api/v1/inventory/stock/export?sort=nothing"))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void 처리_줄_내보내기는_처리_이력_품목별_열이고_수량에_부호가_있다() {
        UUID product = fixtures.product(false);
        UUID a = fixtures.internalLocation();
        UUID b = fixtures.internalLocation();
        fixtures.open(adjuster, product, a, 4, null);
        String transactionNo =
                read(fixtures.transfer(adjuster, today(), product, a, b, 1, null), "$.data.transactionNo");
        String code = itemCode(product);

        List<String> lines = StockFixtures.csvLines(fixtures.get(
                viewer,
                "/api/v1/inventory/stock-transaction/line/export?productId={id}&transactionType=TRANSFER",
                product));
        assertThat(lines.getFirst()).isEqualTo("처리 번호,유형,처리 날짜,Item Code,제품명,단위,위치,상태,소유,수량,시리얼,취소");
        assertThat(lines.subList(1, lines.size()))
                .containsExactlyInAnyOrder(
                        "%s,위치 옮기기,%s,%s,재고 %s,EA,%s,정상,자사,-1,,"
                                .formatted(transactionNo, today(), code, code, locationCode(a)),
                        "%s,위치 옮기기,%s,%s,재고 %s,EA,%s,정상,자사,1,,"
                                .formatted(transactionNo, today(), code, code, locationCode(b)));

        // 조건은 처리 줄 목록과 같다: 초기 재고만 보면 그 줄 하나
        assertThat(StockFixtures.csvLines(fixtures.get(
                        viewer,
                        "/api/v1/inventory/stock-transaction/line/export?productId={id}&transactionType=OPENING",
                        product)))
                .hasSize(2);
    }

    @Test
    void 장비_내보내기는_장비_목록_조건과_정렬로_화면_열을_준다() {
        UUID product = fixtures.product(true);
        UUID location = fixtures.internalLocation();
        String first = StockFixtures.newCode("EXA");
        String second = StockFixtures.newCode("EXB");
        fixtures.open(
                adjuster,
                product,
                location,
                2,
                "[{\"serialNo\":\"%s\"},{\"serialNo\":\"%s\"}]".formatted(second, first));
        String code = itemCode(product);
        String place = locationCode(location);

        List<String> lines = StockFixtures.csvLines(
                fixtures.get(viewer, "/api/v1/equipment/export?locationId={l}&sort=serialNo,asc", location));
        assertThat(lines)
                .containsExactly(
                        "시리얼,상태,Item Code,제품명,단위,현재 위치,소유,납품처,프로젝트,마지막 처리일",
                        "%s,정상 재고,%s,재고 %s,EA,%s %s,자사,,,%s"
                                .formatted(first, code, code, place, place, fixtures.cutover()),
                        "%s,정상 재고,%s,재고 %s,EA,%s %s,자사,,,%s"
                                .formatted(second, code, code, place, place, fixtures.cutover()));

        assertThat(StockFixtures.csvLines(
                        fixtures.get(viewer, "/api/v1/equipment/export?locationId={l}&status=DEFECTIVE", location)))
                .hasSize(1);
    }

    private String itemCode(UUID product) {
        return jdbc.sql("SELECT item_code FROM product.products WHERE id = :id")
                .param("id", product)
                .query(String.class)
                .single();
    }

    private String locationCode(UUID location) {
        return jdbc.sql("SELECT location_code FROM warehouse.locations WHERE id = :id")
                .param("id", location)
                .query(String.class)
                .single();
    }

    private String warehouseName(UUID location) {
        return jdbc.sql("""
                        SELECT w.warehouse_name FROM warehouse.locations l
                        JOIN warehouse.warehouses w ON w.id = l.warehouse_id WHERE l.id = :id
                        """).param("id", location).query(String.class).single();
    }
}
