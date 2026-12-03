package kr.co.unipoint.asset.warehouse;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.util.Collection;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.support.TestLogins;
import kr.co.unipoint.asset.support.TestcontainersConfiguration;
import kr.co.unipoint.asset.warehouse.api.LocationUsage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 위치 목록·상세·등록·수정·삭제 (API 목록 "위치 …", 테이블 정의서 3.7). 조회는 누구나, 나머지는 {@code MASTER_MANAGE}. 이력은 아직 없는 모듈(inventory·
 * equipment) 대신 {@link History}가 알려 준다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, LocationApiTest.History.class})
class LocationApiTest {

    private static final String LOCATIONS = "/api/v1/warehouse/location";
    private static final String LOCATION = "/api/v1/warehouse/location/{id}";

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    TestLogins logins;
    WarehouseFixtures fixtures;
    Cookie manager;
    Cookie viewer;
    UUID warehouse;
    UUID partner;

    @BeforeEach
    void setUp() {
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        fixtures = new WarehouseFixtures(jdbc, mvc);
        manager = logins.loginWithPermissions("MASTER_MANAGE");
        viewer = logins.loginWithPermissions();
        warehouse = fixtures.warehouse(WarehouseFixtures.newCode("W"), "본사 창고");
        partner = fixtures.partner("한빛수리");
    }

    @Test
    void 유형이_없으면_자사_창고_위치로_등록하고_창고를_보여_준다() {
        String code = WarehouseFixtures.newCode("L");

        MvcTestResult result = fixtures.post(manager, LOCATIONS, """
                {"locationCode":"%s","locationName":"지하 4층","warehouseId":"%s","zone":"A","rack":" "}
                """.formatted(code, warehouse));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.locationType").isEqualTo("INTERNAL");
        assertThat(result).bodyJson().extractingPath("$.data.warehouse.id").isEqualTo(warehouse.toString());
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.warehouse.warehouseName")
                .isEqualTo("본사 창고");
        assertThat(result).bodyJson().extractingPath("$.data.partner").isNull();
        assertThat(result).bodyJson().extractingPath("$.data.zone").isEqualTo("A");
        assertThat(result).bodyJson().extractingPath("$.data.rack").isNull();
        assertThat(result).bodyJson().extractingPath("$.data.hasHistory").isEqualTo(false);
    }

    @Test
    void 외부_위치는_상대_업체를_가리키고_이름을_보여_준다() {
        MvcTestResult result =
                fixtures.post(manager, LOCATIONS, """
                {"locationCode":"%s","locationName":"한빛 수리센터","locationType":"REPAIR","partnerId":"%s"}
                """.formatted(WarehouseFixtures.newCode("L"), partner));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.warehouse").isNull();
        assertThat(result).bodyJson().extractingPath("$.data.partner.id").isEqualTo(partner.toString());
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.partner.partnerName")
                .isEqualTo("한빛수리");
    }

    @Test
    void 유형과_창고_상대_업체가_맞지_않으면_400_LOCATION_TYPE_RULE() {
        String[] bodies = {
            "{\"locationCode\":\"%s\",\"locationName\":\"x\"}",
            "{\"locationCode\":\"%s\",\"locationName\":\"x\",\"warehouseId\":\"" + warehouse + "\",\"partnerId\":\""
                    + partner + "\"}",
            "{\"locationCode\":\"%s\",\"locationName\":\"x\",\"locationType\":\"LOAN_OUT\"}",
            "{\"locationCode\":\"%s\",\"locationName\":\"x\",\"locationType\":\"CUSTOMER_SITE\",\"warehouseId\":\""
                    + warehouse + "\",\"partnerId\":\"" + partner + "\"}",
        };
        for (String body : bodies) {
            assertThat(fixtures.post(manager, LOCATIONS, body.formatted(WarehouseFixtures.newCode("L"))))
                    .bodyJson()
                    .extractingPath("$.code")
                    .isEqualTo("LOCATION_TYPE_RULE");
        }
    }

    @Test
    void 사용_중지된_창고_거래처는_고를_수_없고_없는_곳은_400_VALIDATION_FAILED() {
        UUID stopped = fixtures.warehouse(WarehouseFixtures.newCode("W"), "멈춘 창고");
        fixtures.set("warehouse.warehouses", stopped, "is_active = false");
        UUID stoppedPartner = fixtures.partner("멈춘 거래처");
        fixtures.set("partner.partners", stoppedPartner, "is_active = false");
        UUID deletedPartner = fixtures.partner("지운 거래처");
        fixtures.set("partner.partners", deletedPartner, "deleted_at = now()");

        assertThat(fixtures.post(manager, LOCATIONS, internal(stopped)))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("LOCATION_WAREHOUSE_INACTIVE");
        assertThat(fixtures.post(manager, LOCATIONS, external(stoppedPartner)))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("LOCATION_PARTNER_INACTIVE");
        MvcTestResult noWarehouse = fixtures.post(manager, LOCATIONS, internal(UUID.randomUUID()));
        assertThat(noWarehouse).bodyJson().extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
        assertThat(noWarehouse)
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("warehouseId");
        assertThat(fixtures.post(manager, LOCATIONS, external(deletedPartner)))
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("partnerId");
    }

    @Test
    void 삭제된_위치와도_코드가_겹치면_400_LOCATION_CODE_DUPLICATE() {
        String deleted = WarehouseFixtures.newCode("L");
        fixtures.set("warehouse.locations", fixtures.internalLocation(warehouse, deleted, "지움"), "deleted_at = now()");
        UUID id = fixtures.internalLocation(warehouse, WarehouseFixtures.newCode("L"), "있음");

        assertThat(fixtures.post(manager, LOCATIONS, internal(warehouse, deleted)))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("LOCATION_CODE_DUPLICATE");
        assertThat(fixtures.patch(manager, LOCATION, id, "{\"version\":0,\"locationCode\":\"" + deleted + "\"}"))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("LOCATION_CODE_DUPLICATE");
    }

    @Test
    void 권한이_없어도_창고_유형_상대_업체_검색어로_목록을_본다() {
        String tag = WarehouseFixtures.newCode("LL");
        UUID other = fixtures.warehouse(WarehouseFixtures.newCode("W"), "다른 창고");
        UUID a = fixtures.internalLocation(warehouse, tag + "-A", "선반 A");
        fixtures.internalLocation(other, tag + "-B", "선반 B");
        UUID repair = fixtures.externalLocation("REPAIR", partner, tag + "-C", "수리처");
        UUID site = fixtures.externalLocation("CUSTOMER_SITE", partner, tag + "-D", "현장");
        fixtures.set(
                "warehouse.locations", fixtures.internalLocation(warehouse, tag + "-E", "지움"), "deleted_at = now()");

        MvcTestResult all = fixtures.get(viewer, LOCATIONS + "?keyword=" + tag);
        MvcTestResult inWarehouse = fixtures.get(viewer, LOCATIONS + "?keyword=" + tag + "&warehouseId=" + warehouse);
        MvcTestResult external =
                fixtures.get(viewer, LOCATIONS + "?keyword=" + tag + "&locationType=REPAIR&locationType=CUSTOMER_SITE");
        MvcTestResult ofPartner = fixtures.get(viewer, LOCATIONS + "?partnerId=" + partner + "&sort=locationCode,desc");

        assertThat(all).hasStatus(HttpStatus.OK);
        assertThat(all).bodyJson().extractingPath("$.data.totalCount").isEqualTo(4);
        assertThat(inWarehouse).bodyJson().extractingPath("$.data.items[0].id").isEqualTo(a.toString());
        assertThat(inWarehouse).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(external).bodyJson().extractingPath("$.data.totalCount").isEqualTo(2);
        assertThat(external)
                .bodyJson()
                .extractingPath("$.data.items[0].partner.partnerName")
                .isEqualTo("한빛수리");
        assertThat(ofPartner).bodyJson().extractingPath("$.data.items[0].id").isEqualTo(site.toString());
        assertThat(ofPartner).bodyJson().extractingPath("$.data.items[1].id").isEqualTo(repair.toString());
        assertThat(fixtures.get(viewer, LOCATION, repair))
                .bodyJson()
                .extractingPath("$.data.locationType")
                .isEqualTo("REPAIR");
    }

    @Test
    void 유형을_바꾸면_맞지_않는_쪽을_비우고_새_상대_업체를_검사한다() {
        UUID id = fixtures.internalLocation(warehouse, WarehouseFixtures.newCode("L"), "선반");
        UUID stoppedPartner = fixtures.partner("멈춘 거래처");
        fixtures.set("partner.partners", stoppedPartner, "is_active = false");

        assertThat(fixtures.patch(manager, LOCATION, id, "{\"version\":0,\"locationType\":\"REPAIR\"}"))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("LOCATION_TYPE_RULE");
        assertThat(fixtures.patch(
                        manager,
                        LOCATION,
                        id,
                        "{\"version\":0,\"locationType\":\"REPAIR\",\"partnerId\":\"" + stoppedPartner + "\"}"))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("LOCATION_PARTNER_INACTIVE");
        MvcTestResult changed = fixtures.patch(
                manager, LOCATION, id, "{\"version\":0,\"locationType\":\"REPAIR\",\"partnerId\":\"" + partner + "\"}");

        assertThat(changed).hasStatus(HttpStatus.OK);
        assertThat(changed).bodyJson().extractingPath("$.data.warehouse").isNull();
        assertThat(changed)
                .bodyJson()
                .extractingPath("$.data.partner.partnerName")
                .isEqualTo("한빛수리");
        assertThat(changed).bodyJson().extractingPath("$.data.version").isEqualTo(1);
    }

    @Test
    void 이력이_있으면_유형_창고_상대_업체는_못_바꾸고_못_지우지만_이름과_사용_여부는_바꾼다() {
        UUID other = fixtures.warehouse(WarehouseFixtures.newCode("W"), "다른 창고");
        UUID id = fixtures.internalLocation(warehouse, WarehouseFixtures.newCode("L"), "선반");
        History.LOCATIONS.add(id);

        assertThat(fixtures.get(viewer, LOCATION, id))
                .bodyJson()
                .extractingPath("$.data.hasHistory")
                .isEqualTo(true);
        assertThat(fixtures.patch(manager, LOCATION, id, "{\"version\":0,\"warehouseId\":\"" + other + "\"}"))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("LOCATION_HAS_HISTORY");
        assertThat(fixtures.delete(manager, LOCATION, id, 0))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("LOCATION_HAS_HISTORY");
        MvcTestResult renamed = fixtures.patch(
                manager,
                LOCATION,
                id,
                "{\"version\":0,\"locationName\":\"선반 2\",\"warehouseId\":\"" + warehouse + "\",\"isActive\":false}");
        assertThat(renamed).hasStatus(HttpStatus.OK);
        assertThat(renamed).bodyJson().extractingPath("$.data.locationName").isEqualTo("선반 2");
        assertThat(renamed).bodyJson().extractingPath("$.data.isActive").isEqualTo(false);
    }

    @Test
    void 이력이_없는_위치는_지우고_version이_다르면_409() {
        UUID id = fixtures.internalLocation(warehouse, WarehouseFixtures.newCode("L"), "선반");

        assertThat(fixtures.delete(manager, LOCATION, id, 1)).hasStatus(HttpStatus.CONFLICT);
        assertThat(fixtures.delete(manager, LOCATION, id, 0)).hasStatus(HttpStatus.OK);
        assertThat(fixtures.get(viewer, LOCATION, id)).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void 외부_위치가_가리키는_거래처는_지울_수_없다_위치를_지우면_지운다() {
        UUID location = fixtures.externalLocation("LOAN_OUT", partner, WarehouseFixtures.newCode("L"), "대여처");
        Cookie partnerManager = logins.loginWithPermissions("PARTNER_MANAGE");

        assertThat(fixtures.delete(partnerManager, "/api/v1/partner/{id}", partner, 0))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("PARTNER_HAS_HISTORY");
        assertThat(fixtures.delete(manager, LOCATION, location, 0)).hasStatus(HttpStatus.OK);
        assertThat(fixtures.delete(partnerManager, "/api/v1/partner/{id}", partner, 0))
                .hasStatus(HttpStatus.OK);
    }

    @Test
    void MASTER_MANAGE가_없으면_등록_수정_삭제는_403() {
        UUID id = fixtures.internalLocation(warehouse, WarehouseFixtures.newCode("L"), "선반");

        assertThat(fixtures.post(viewer, LOCATIONS, internal(warehouse))).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.patch(viewer, LOCATION, id, "{\"version\":0,\"note\":\"x\"}"))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.delete(viewer, LOCATION, id, 0)).hasStatus(HttpStatus.FORBIDDEN);
    }

    private static String internal(UUID warehouseId) {
        return internal(warehouseId, WarehouseFixtures.newCode("L"));
    }

    private static String internal(UUID warehouseId, String code) {
        return "{\"locationCode\":\"" + code + "\",\"locationName\":\"위치\",\"warehouseId\":\"" + warehouseId + "\"}";
    }

    private static String external(UUID partnerId) {
        return "{\"locationCode\":\"" + WarehouseFixtures.newCode("L")
                + "\",\"locationName\":\"수리처\",\"locationType\":\"REPAIR\",\"partnerId\":\"" + partnerId + "\"}";
    }

    /** 원장·장비 대신 이력을 알려 준다. 여기에 넣은 위치는 이력이 있다. */
    @TestConfiguration
    static class History implements LocationUsage {

        static final Set<UUID> LOCATIONS = ConcurrentHashMap.newKeySet();

        @Override
        public Set<UUID> withHistory(Collection<UUID> locationIds) {
            return locationIds.stream().filter(LOCATIONS::contains).collect(Collectors.toSet());
        }
    }
}
