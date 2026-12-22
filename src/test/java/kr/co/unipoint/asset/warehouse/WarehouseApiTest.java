package kr.co.unipoint.asset.warehouse;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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

/** 창고 목록·상세·등록·수정·삭제 (API 목록 "창고 …"). 조회는 누구나, 나머지는 {@code MASTER_MANAGE}. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class WarehouseApiTest {

    private static final String WAREHOUSES = "/api/v1/warehouse";
    private static final String WAREHOUSE = "/api/v1/warehouse/{id}";

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    WarehouseFixtures fixtures;
    Cookie manager;
    Cookie viewer;

    @BeforeEach
    void setUp() {
        TestLogins logins = new TestLogins(mvc, jdbc, passwordEncoder);
        fixtures = new WarehouseFixtures(jdbc, mvc);
        manager = logins.loginWithPermissions("MASTER_MANAGE");
        viewer = logins.loginWithPermissions();
    }

    @Test
    void MS8_지우지_않은_위치가_있으면_hasLocations가_true다() {
        String tag = WarehouseFixtures.newCode("WH");
        UUID empty = fixtures.warehouse(tag + "-E", "빈 창고");
        UUID used = fixtures.warehouse(tag + "-U", "위치 있는 창고");
        fixtures.internalLocation(used, tag + "-L", "선반");

        assertThat(fixtures.get(viewer, WAREHOUSE, empty))
                .bodyJson()
                .extractingPath("$.data.hasLocations")
                .isEqualTo(false);
        assertThat(fixtures.get(viewer, WAREHOUSE, used))
                .bodyJson()
                .extractingPath("$.data.hasLocations")
                .isEqualTo(true);
    }

    @Test
    void 권한이_없어도_목록과_상세를_본다_검색어_상태_정렬() {
        String tag = WarehouseFixtures.newCode("WL");
        UUID b = fixtures.warehouse(tag + "-B", "가 창고");
        UUID a = fixtures.warehouse(tag + "-A", "나 창고");
        fixtures.set("warehouse.warehouses", fixtures.warehouse(tag + "-C", "지운 창고"), "deleted_at = now()");
        fixtures.set("warehouse.warehouses", b, "is_active = false");

        MvcTestResult all = fixtures.get(viewer, WAREHOUSES + "?keyword=" + tag.toLowerCase());
        MvcTestResult active = fixtures.get(viewer, WAREHOUSES + "?keyword=" + tag + "&isActive=true");
        MvcTestResult byName = fixtures.get(viewer, WAREHOUSES + "?keyword=" + tag + "&sort=warehouseName,desc");

        assertThat(all).hasStatus(HttpStatus.OK);
        assertThat(all).bodyJson().extractingPath("$.data.totalCount").isEqualTo(2);
        assertThat(all).bodyJson().extractingPath("$.data.items[0].id").isEqualTo(a.toString());
        assertThat(active).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(byName)
                .bodyJson()
                .extractingPath("$.data.items[0].warehouseName")
                .isEqualTo("나 창고");
        assertThat(fixtures.get(viewer, WAREHOUSE, b))
                .bodyJson()
                .extractingPath("$.data.isActive")
                .isEqualTo(false);
        assertThat(fixtures.get(viewer, WAREHOUSES + "?sort=address")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void 사용_중으로_등록하고_빈_선택_항목은_값_없음() {
        String code = WarehouseFixtures.newCode("W");

        MvcTestResult result = fixtures.post(manager, WAREHOUSES, """
                {"warehouseCode":"%s","warehouseName":"본사 창고","address":" "}
                """.formatted(code));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.warehouseCode").isEqualTo(code);
        assertThat(result).bodyJson().extractingPath("$.data.address").isNull();
        assertThat(result).bodyJson().extractingPath("$.data.isActive").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.data.version").isEqualTo(0);
    }

    @Test
    void 삭제된_창고와도_코드가_겹치면_400_WAREHOUSE_CODE_DUPLICATE() {
        String live = WarehouseFixtures.newCode("W");
        String deleted = WarehouseFixtures.newCode("W");
        fixtures.warehouse(live, "있음");
        fixtures.set("warehouse.warehouses", fixtures.warehouse(deleted, "지움"), "deleted_at = now()");

        assertThat(fixtures.post(manager, WAREHOUSES, body(live)))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("WAREHOUSE_CODE_DUPLICATE");
        assertThat(fixtures.post(manager, WAREHOUSES, body(deleted)))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("WAREHOUSE_CODE_DUPLICATE");
        assertThat(fixtures.post(manager, WAREHOUSES, "{\"warehouseCode\":\"\",\"warehouseName\":\"x\"}"))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void 같은_코드로_동시에_등록하면_하나만_201() throws Exception {
        String code = WarehouseFixtures.newCode("W");
        int threads = 4;
        CountDownLatch start = new CountDownLatch(1);
        Callable<Integer> task = () -> {
            start.await();
            return fixtures.post(manager, WAREHOUSES, body(code)).getResponse().getStatus();
        };
        List<Integer> statuses = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(task));
            }
            start.countDown();
            for (Future<Integer> f : futures) {
                statuses.add(f.get());
            }
        }

        assertThat(statuses).containsOnlyOnce(201);
        assertThat(statuses).filteredOn(s -> s != 201).allMatch(s -> s == 400);
    }

    @Test
    void 보낸_항목만_바꾸고_version이_다르면_409_코드가_겹치면_400() {
        String other = WarehouseFixtures.newCode("W");
        fixtures.warehouse(other, "다른 창고");
        UUID id = fixtures.warehouse(WarehouseFixtures.newCode("W"), "본사 창고");

        MvcTestResult changed =
                fixtures.patch(manager, WAREHOUSE, id, "{\"version\":0,\"address\":\"서울\",\"isActive\":false}");

        assertThat(changed).hasStatus(HttpStatus.OK);
        assertThat(changed).bodyJson().extractingPath("$.data.warehouseName").isEqualTo("본사 창고");
        assertThat(changed).bodyJson().extractingPath("$.data.address").isEqualTo("서울");
        assertThat(changed).bodyJson().extractingPath("$.data.isActive").isEqualTo(false);
        assertThat(changed).bodyJson().extractingPath("$.data.version").isEqualTo(1);
        assertThat(fixtures.patch(manager, WAREHOUSE, id, "{\"version\":0,\"note\":\"늦음\"}"))
                .hasStatus(HttpStatus.CONFLICT);
        assertThat(fixtures.patch(manager, WAREHOUSE, id, "{\"version\":1,\"warehouseCode\":\"" + other + "\"}"))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("WAREHOUSE_CODE_DUPLICATE");
    }

    @Test
    void 위치가_있으면_400_WAREHOUSE_IN_USE_삭제된_위치만_있으면_지운다() {
        UUID used = fixtures.warehouse(WarehouseFixtures.newCode("W"), "위치 있음");
        fixtures.internalLocation(used, WarehouseFixtures.newCode("L"), "있는 위치");
        UUID emptied = fixtures.warehouse(WarehouseFixtures.newCode("W"), "위치를 지운 창고");
        UUID location = fixtures.internalLocation(emptied, WarehouseFixtures.newCode("L"), "지운 위치");
        fixtures.set("warehouse.locations", location, "deleted_at = now()");

        assertThat(fixtures.delete(manager, WAREHOUSE, used, 0))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("WAREHOUSE_IN_USE");
        assertThat(fixtures.delete(manager, WAREHOUSE, emptied, 1)).hasStatus(HttpStatus.CONFLICT);
        assertThat(fixtures.delete(manager, WAREHOUSE, emptied, 0)).hasStatus(HttpStatus.OK);
        assertThat(fixtures.get(viewer, WAREHOUSE, emptied)).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void MASTER_MANAGE가_없으면_등록_수정_삭제는_403() {
        UUID id = fixtures.warehouse(WarehouseFixtures.newCode("W"), "본사 창고");

        assertThat(fixtures.post(viewer, WAREHOUSES, body(WarehouseFixtures.newCode("W"))))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.patch(viewer, WAREHOUSE, id, "{\"version\":0,\"note\":\"x\"}"))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.delete(viewer, WAREHOUSE, id, 0)).hasStatus(HttpStatus.FORBIDDEN);
    }

    private static String body(String code) {
        return "{\"warehouseCode\":\"" + code + "\",\"warehouseName\":\"창고\"}";
    }
}
