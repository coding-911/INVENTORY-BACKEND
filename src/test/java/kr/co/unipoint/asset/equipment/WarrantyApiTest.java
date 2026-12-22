package kr.co.unipoint.asset.equipment;

import static kr.co.unipoint.asset.support.StockFixtures.newCode;
import static kr.co.unipoint.asset.support.StockFixtures.read;
import static kr.co.unipoint.asset.support.StockFixtures.today;
import static kr.co.unipoint.asset.support.TestLogins.xsrf;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.util.UUID;
import kr.co.unipoint.asset.equipment.application.WarrantyExpiryNotices;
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

/** 보증 목록·상세·넣기·고치기와 만료 알림 (API 목록 "보증 목록", "장비 보증 상세", "장비 보증 넣기·고치기", #75·#95, INV-25·INV-69). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class WarrantyApiTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    WarrantyExpiryNotices notices;

    StockFixtures fixtures;
    TestLogins logins;
    Cookie adjuster;
    Cookie operator;
    Cookie viewer;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        adjuster = logins.loginWithPermissions("STOCK_ADJUST");
        operator = logins.loginWithPermissions("STOCK_OPERATE");
        viewer = logins.loginWithPermissions();
        fixtures.cutover();
    }

    @Test
    void 보증이_없는_장비는_미확인으로_보이고_처음_채울_때는_사유가_없어도_된다() {
        String id = delivered(newCode("SN"));

        MvcTestResult empty = fixtures.get(viewer, "/api/v1/equipment/{id}/warranty", id);
        assertThat(empty).hasStatus(HttpStatus.OK);
        assertThat(empty).bodyJson().extractingPath("$.data.status").isEqualTo("UNKNOWN");
        assertThat(empty).bodyJson().extractingPath("$.data.version").isNull();
        assertThat(empty).bodyJson().extractingPath("$.data.changes").asArray().isEmpty();

        MvcTestResult filled = patch(operator, id, """
                {"startDate":"2026-01-01","endDate":"2027-12-31","note":"납품일 기준","version":null}
                """);

        assertThat(filled).hasStatus(HttpStatus.OK);
        assertThat(filled).bodyJson().extractingPath("$.data.status").isEqualTo("CONFIRMED");
        assertThat(filled).bodyJson().extractingPath("$.data.basis").isEqualTo("DELIVERY");
        assertThat(filled).bodyJson().extractingPath("$.data.version").isEqualTo(0);
        assertThat(filled)
                .bodyJson()
                .extractingPath("$.data.changes[0].oldEndDate")
                .isNull();
        assertThat(filled)
                .bodyJson()
                .extractingPath("$.data.changes[0].newEndDate")
                .isEqualTo("2027-12-31");
        assertThat(filled)
                .bodyJson()
                .extractingPath("$.data.changes[0].changedBy.id")
                .isEqualTo(logins.idOf(operator).toString());
    }

    @Test
    void 넣은_날짜를_바꾸거나_지우려면_사유가_있어야_하고_바꾼_기록이_남는다() {
        String id = delivered(newCode("SN"));
        patch(operator, id, "{\"startDate\":\"2026-01-01\",\"endDate\":\"2027-12-31\",\"version\":null}");

        MvcTestResult noReason =
                patch(operator, id, "{\"startDate\":\"2026-01-01\",\"endDate\":\"2028-12-31\",\"version\":0}");
        assertThat(noReason).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(noReason).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("reason");

        MvcTestResult cleared = patch(operator, id, """
                {"startDate":"2026-01-01","endDate":null,"basis":"MANUFACTURER","reason":"제조사 확인 중","version":0}
                """);
        assertThat(cleared).hasStatus(HttpStatus.OK);
        assertThat(cleared).bodyJson().extractingPath("$.data.status").isEqualTo("UNKNOWN");
        assertThat(cleared).bodyJson().extractingPath("$.data.basis").isEqualTo("MANUFACTURER");
        assertThat(cleared)
                .bodyJson()
                .extractingPath("$.data.changes")
                .asArray()
                .hasSize(2);
        assertThat(cleared)
                .bodyJson()
                .extractingPath("$.data.changes[0].oldEndDate")
                .isEqualTo("2027-12-31");
        assertThat(cleared)
                .bodyJson()
                .extractingPath("$.data.changes[0].newEndDate")
                .isNull();
        assertThat(cleared)
                .bodyJson()
                .extractingPath("$.data.changes[0].reason")
                .isEqualTo("제조사 확인 중");

        // 비고만 바꾸면 사유가 없어도 되고 날짜 변경 기록도 늘지 않는다.
        MvcTestResult noteOnly = patch(operator, id, """
                {"startDate":"2026-01-01","basis":"MANUFACTURER","note":"메모","version":1}
                """);
        assertThat(noteOnly).hasStatus(HttpStatus.OK);
        assertThat(noteOnly)
                .bodyJson()
                .extractingPath("$.data.changes")
                .asArray()
                .hasSize(2);
    }

    @Test
    void 만료일이_시작일보다_앞서면_400이고_version이_다르면_409다() {
        String id = delivered(newCode("SN"));

        MvcTestResult order =
                patch(operator, id, "{\"startDate\":\"2027-01-01\",\"endDate\":\"2026-12-31\",\"version\":null}");
        assertThat(order).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(order).bodyJson().extractingPath("$.code").isEqualTo("WARRANTY_DATE_ORDER");

        assertThat(patch(operator, id, "{\"startDate\":\"2026-01-01\",\"version\":3}"))
                .hasStatus(HttpStatus.CONFLICT);
        patch(operator, id, "{\"startDate\":\"2026-01-01\",\"version\":null}");
        assertThat(patch(operator, id, "{\"startDate\":\"2026-01-01\",\"version\":null}"))
                .hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void 재고_처리_권한이_있어야_고치고_없는_장비는_404다() {
        String id = delivered(newCode("SN"));

        assertThat(patch(viewer, id, "{\"version\":null}")).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(patch(operator, UUID.randomUUID().toString(), "{\"version\":null}"))
                .hasStatus(HttpStatus.NOT_FOUND);
        assertThat(fixtures.get(viewer, "/api/v1/equipment/{id}/warranty", UUID.randomUUID()))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void 목록은_보증이_없는_장비도_미확인으로_찾고_만료가_가까운_것만_볼_수_있다() {
        String prefix = newCode("WL");
        String unknown = delivered(prefix + "-A");
        String expiring = delivered(prefix + "-B");
        String later = delivered(prefix + "-C");
        patch(
                operator,
                expiring,
                "{\"startDate\":\"%s\",\"endDate\":\"%s\",\"version\":null}"
                        .formatted(today().minusYears(1), today().plusDays(10)));
        patch(
                operator,
                later,
                "{\"startDate\":\"%s\",\"endDate\":\"%s\",\"version\":null}"
                        .formatted(today().minusYears(1), today().plusDays(100)));

        MvcTestResult all = fixtures.get(viewer, "/api/v1/equipment/warranty?serialNo=" + prefix);
        assertThat(all).bodyJson().extractingPath("$.data.totalCount").isEqualTo(3);
        // 만료일이 이른 것부터, 빈 만료일은 뒤.
        assertThat(all)
                .bodyJson()
                .extractingPath("$.data.items[0].equipment.id")
                .isEqualTo(expiring);
        assertThat(all)
                .bodyJson()
                .extractingPath("$.data.items[2].equipment.id")
                .isEqualTo(unknown);

        MvcTestResult unknowns = fixtures.get(viewer, "/api/v1/equipment/warranty?status=UNKNOWN&serialNo=" + prefix);
        assertThat(unknowns).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(unknowns)
                .bodyJson()
                .extractingPath("$.data.items[0].equipment.id")
                .isEqualTo(unknown);

        MvcTestResult soon =
                fixtures.get(viewer, "/api/v1/equipment/warranty?expiringWithinDays=30&serialNo=" + prefix);
        assertThat(soon).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(soon)
                .bodyJson()
                .extractingPath("$.data.items[0].equipment.id")
                .isEqualTo(expiring);
        assertThat(soon).bodyJson().extractingPath("$.data.items[0].changes").isNull();

        assertThat(fixtures.get(viewer, "/api/v1/equipment/warranty?expiringWithinDays=400"))
                .hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(fixtures.get(viewer, "/api/v1/equipment/warranty?serialNo=WL"))
                .hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void 교체로_보증을_넘긴_장비의_줄에는_이어받은_장비가_실리고_교체하지_않은_장비는_null이다() {
        String prefix = newCode("WR");
        UUID product = fixtures.product(true);
        String original = delivered(product, prefix + "-A");
        String untouched = delivered(product, prefix + "-B");
        MvcTestResult opened = fixtures.open(
                adjuster, product, fixtures.internalLocation(), 1, "[{\"serialNo\":\"%s\"}]".formatted(prefix + "-C"));
        String replacement = read(opened, "$.data.lines[0].equipment.id");
        assertThat(fixtures.post(operator, "/api/v1/delivery/exchange", """
                        {"businessDate":"%s","reason":"초기 불량 교체","items":[{"returnedEquipmentId":"%s",
                         "receiveLocationId":"%s","replacementEquipmentId":"%s"}]}
                        """.formatted(
                                today(), original, fixtures.internalLocation(), replacement)))
                .hasStatus(HttpStatus.CREATED);

        MvcTestResult replaced = fixtures.get(viewer, "/api/v1/equipment/warranty?serialNo=" + prefix + "-A");
        assertThat(replaced).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(replaced)
                .bodyJson()
                .extractingPath("$.data.items[0].equipment.replacedByEquipmentId")
                .isEqualTo(replacement);
        assertThat(replaced)
                .bodyJson()
                .extractingPath("$.data.items[0].equipment.replacedBySerialNo")
                .isEqualTo(prefix + "-C");
        MvcTestResult kept = fixtures.get(viewer, "/api/v1/equipment/warranty?serialNo=" + prefix + "-B");
        assertThat(kept)
                .bodyJson()
                .extractingPath("$.data.items[0].equipment.id")
                .isEqualTo(untouched);
        assertThat(kept)
                .bodyJson()
                .extractingPath("$.data.items[0].equipment.replacedByEquipmentId")
                .isNull();
        assertThat(kept)
                .bodyJson()
                .extractingPath("$.data.items[0].equipment.replacedBySerialNo")
                .isNull();
        // 장비 목록(거래처 상세의 납품한 장비)·상세도 같은 이름으로 싣는다.
        MvcTestResult equipment = fixtures.get(viewer, "/api/v1/equipment?serialNo=" + prefix + "-A");
        assertThat(equipment)
                .bodyJson()
                .extractingPath("$.data.items[0].replacedBySerialNo")
                .isEqualTo(prefix + "-C");
        assertThat(fixtures.get(viewer, "/api/v1/equipment/{id}", untouched))
                .bodyJson()
                .extractingPath("$.data.replacedBySerialNo")
                .isNull();
    }

    @Test
    void 만료_알림은_같은_만료일에_한_번만_가고_만료일이_바뀌면_다시_간다() {
        UUID recipient = logins.idOf(operator);
        String id = delivered(newCode("SN"));
        patch(
                operator,
                id,
                "{\"startDate\":\"%s\",\"endDate\":\"%s\",\"version\":null}"
                        .formatted(today().minusYears(1), today().plusDays(20)));

        assertThat(notices.run()).isPositive();
        assertThat(notifiedEndDate(id)).isEqualTo(today().plusDays(20));
        assertThat(notificationCount(recipient)).isEqualTo(1);

        notices.run();
        assertThat(notificationCount(recipient)).isEqualTo(1);

        patch(
                operator,
                id,
                "{\"startDate\":\"%s\",\"endDate\":\"%s\",\"reason\":\"연장 확인\",\"version\":0}"
                        .formatted(today().minusYears(1), today().plusDays(25)));
        assertThat(notices.run()).isPositive();
        assertThat(notifiedEndDate(id)).isEqualTo(today().plusDays(25));
        assertThat(notificationCount(recipient)).isEqualTo(2);
    }

    @Test
    void 매일_도는_만료_알림은_알림과_알린_날짜를_함께_저장한다() {
        UUID recipient = logins.idOf(operator);
        String id = delivered(newCode("SN"));
        patch(
                operator,
                id,
                "{\"startDate\":\"%s\",\"endDate\":\"%s\",\"version\":null}"
                        .formatted(today().minusYears(1), today().plusDays(20)));

        notices.daily();
        notices.daily();

        assertThat(notifiedEndDate(id)).isEqualTo(today().plusDays(20));
        assertThat(notificationCount(recipient)).isEqualTo(1);
    }

    @Test
    void 만료가_30일보다_멀거나_재고에_있는_장비는_알리지_않는다() {
        String far = delivered(newCode("SN"));
        patch(
                operator,
                far,
                "{\"startDate\":\"%s\",\"endDate\":\"%s\",\"version\":null}"
                        .formatted(today().minusYears(1), today().plusDays(31)));
        MvcTestResult opened = fixtures.open(
                adjuster, fixtures.product(true), fixtures.internalLocation(), 1, "[{\"serialNo\":null}]");
        String stocked = read(opened, "$.data.lines[0].equipment.id");
        patch(
                operator,
                stocked,
                "{\"startDate\":\"%s\",\"endDate\":\"%s\",\"version\":null}"
                        .formatted(today().minusYears(1), today().plusDays(5)));

        notices.run();

        assertThat(notifiedEndDate(far)).isNull();
        assertThat(notifiedEndDate(stocked)).isNull();
    }

    private LocalDate notifiedEndDate(String equipmentId) {
        return jdbc.sql("SELECT expiry_notified_end_date FROM equipment.warranties WHERE equipment_id = :id")
                .param("id", UUID.fromString(equipmentId))
                .query((rs, n) -> rs.getObject(1, LocalDate.class))
                .list()
                .getFirst();
    }

    private int notificationCount(UUID recipient) {
        return jdbc.sql("""
                        SELECT count(*) FROM admin.notifications
                        WHERE recipient_user_id = :user AND notification_type = 'WARRANTY_EXPIRING'
                        """).param("user", recipient).query(Integer.class).single();
    }

    /** 기준일 전에 납품된 장비 하나. */
    private String delivered(String serial) {
        return delivered(fixtures.product(true), serial);
    }

    private String delivered(UUID product, String serial) {
        UUID project =
                jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, created_by)
                        VALUES (:code, '보증', uuidv7()) RETURNING id
                        """).param("code", newCode("W-")).query(UUID.class).single();
        MvcTestResult result = fixtures.post(adjuster, "/api/v1/equipment/pre-cutover-delivery", """
                {"items":[{"productId":"%s","serialNo":"%s","deliveredPartnerId":"%s","projectId":"%s",
                 "deliveredDate":"%s"}]}
                """.formatted(
                product, serial, fixtures.partner(), project, fixtures.cutover().minusDays(1)));
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return read(result, "$.data[0].id");
    }

    private MvcTestResult patch(Cookie session, String id, String body) {
        return mvc.patch()
                .uri("/api/v1/equipment/{id}/warranty", id)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }
}
