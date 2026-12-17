package kr.co.unipoint.asset.product;

import static kr.co.unipoint.asset.support.StockFixtures.newCode;
import static kr.co.unipoint.asset.support.StockFixtures.read;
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

/** 구성 묶음 목록·상세·만들기·수정·삭제 (API 목록 "구성 묶음 …"). 조회는 누구나, 나머지는 {@code MASTER_MANAGE}. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class BundleApiTest {

    private static final String BUNDLE = "/api/v1/product/bundle";

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    StockFixtures fixtures;
    TestLogins logins;
    Cookie manager;
    Cookie viewer;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        manager = logins.loginWithPermissions("MASTER_MANAGE");
        viewer = logins.loginWithPermissions();
    }

    @Test
    void 만들고_찾고_구성을_통째로_바꾸고_삭제한다() {
        UUID ups = fixtures.product(false);
        UUID battery = fixtures.product(false);
        UUID cable = fixtures.product(false);
        String code = newCode("GXE");

        MvcTestResult created = fixtures.post(manager, BUNDLE, """
                {"bundleCode":"%s","bundleName":"GXE3 세트","note":"구성비 확정",
                 "components":[{"productId":"%s","quantityPerSet":1},{"productId":"%s","quantityPerSet":4}]}
                """.formatted(code, ups, battery));

        assertThat(created).hasStatus(HttpStatus.CREATED);
        String id = read(created, "$.data.id");
        assertThat(created).bodyJson().extractingPath("$.data.isActive").isEqualTo(true);
        assertThat(created).bodyJson().extractingPath("$.data.hasHistory").isEqualTo(false);
        assertThat(created)
                .bodyJson()
                .extractingPath("$.data.components[1].product.id")
                .isEqualTo(battery.toString());
        assertThat(created)
                .bodyJson()
                .extractingPath("$.data.components[1].quantityPerSet")
                .isEqualTo(4);

        MvcTestResult byProduct = fixtures.get(viewer, BUNDLE + "?productId={p}&keyword={k}", battery, code);
        assertThat(byProduct).hasStatus(HttpStatus.OK);
        assertThat(byProduct).bodyJson().extractingPath("$.data.items[0].id").isEqualTo(id);
        assertThat(byProduct)
                .bodyJson()
                .extractingPath("$.data.items[0].components.length()")
                .isEqualTo(2);
        MvcTestResult none = fixtures.get(viewer, BUNDLE + "?productId={p}&keyword={k}", cable, code);
        assertThat(none).bodyJson().extractingPath("$.data.totalCount").isEqualTo(0);
        MvcTestResult pastLast = fixtures.get(viewer, BUNDLE + "?keyword={k}&page=9", code);
        assertThat(pastLast).hasStatus(HttpStatus.OK);
        assertThat(pastLast).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(pastLast).bodyJson().extractingPath("$.data.items.length()").isEqualTo(0);

        MvcTestResult updated = patch(manager, id, """
                {"version":0,"bundleName":"GXE3 새 세트","isActive":false,
                 "components":[{"productId":"%s","quantityPerSet":2},{"productId":"%s","quantityPerSet":1}]}
                """.formatted(cable, ups));
        assertThat(updated).hasStatus(HttpStatus.OK);
        assertThat(updated).bodyJson().extractingPath("$.data.bundleName").isEqualTo("GXE3 새 세트");
        assertThat(updated).bodyJson().extractingPath("$.data.isActive").isEqualTo(false);
        assertThat(updated).bodyJson().extractingPath("$.data.note").isEqualTo("구성비 확정");
        assertThat(updated)
                .bodyJson()
                .extractingPath("$.data.components[0].product.id")
                .isEqualTo(cable.toString());
        assertThat(updated)
                .bodyJson()
                .extractingPath("$.data.components.length()")
                .isEqualTo(2);
        int version = read(updated, "$.data.version");
        MvcTestResult inactive = fixtures.get(viewer, BUNDLE + "?keyword={k}&isActive=false", code);
        assertThat(inactive).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);

        assertThat(delete(manager, id, version - 1)).hasStatus(HttpStatus.CONFLICT);
        assertThat(delete(manager, id, version)).hasStatus(HttpStatus.OK);
        assertThat(fixtures.get(viewer, BUNDLE + "/{id}", id)).hasStatus(HttpStatus.NOT_FOUND);
        MvcTestResult reused = fixtures.post(manager, BUNDLE, """
                {"bundleCode":"%s","bundleName":"다시","components":[]}""".formatted(code));
        assertThat(reused).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(reused).bodyJson().extractingPath("$.code").isEqualTo("BUNDLE_CODE_DUPLICATE");
    }

    @Test
    void 같은_구성품_두_줄과_사용_중지된_제품은_넣을_수_없다() {
        UUID ups = fixtures.product(false);
        UUID stopped = fixtures.product(false);
        fixtures.set("product.products", stopped, "is_active = false");

        MvcTestResult duplicate = fixtures.post(manager, BUNDLE, """
                {"bundleCode":"%s","bundleName":"겹침",
                 "components":[{"productId":"%s","quantityPerSet":1},{"productId":"%s","quantityPerSet":2}]}
                """.formatted(newCode("B"), ups, ups));
        assertThat(duplicate).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(duplicate).bodyJson().extractingPath("$.code").isEqualTo("BUNDLE_COMPONENT_DUPLICATE");

        MvcTestResult inactive = fixtures.post(manager, BUNDLE, """
                {"bundleCode":"%s","bundleName":"중지",
                 "components":[{"productId":"%s","quantityPerSet":1},{"productId":"%s","quantityPerSet":1}]}
                """.formatted(newCode("B"), ups, stopped));
        assertThat(inactive).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(inactive).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("components[1].productId");
        assertThat(inactive).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("INACTIVE");

        MvcTestResult zero = fixtures.post(manager, BUNDLE, """
                {"bundleCode":"%s","bundleName":"영","components":[{"productId":"%s","quantityPerSet":0}]}
                """.formatted(newCode("B"), ups));
        assertThat(zero).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void 이미_든_구성품은_사용_중지돼도_수정에서_그대로_둘_수_있다() {
        UUID ups = fixtures.product(false);
        UUID battery = fixtures.product(false);
        MvcTestResult created = fixtures.post(manager, BUNDLE, """
                {"bundleCode":"%s","bundleName":"유지","components":[{"productId":"%s","quantityPerSet":1}]}
                """.formatted(newCode("B"), ups));
        String id = read(created, "$.data.id");
        fixtures.set("product.products", ups, "is_active = false");

        MvcTestResult updated = patch(manager, id, """
                {"version":0,"components":[{"productId":"%s","quantityPerSet":3},{"productId":"%s","quantityPerSet":2}]}
                """.formatted(ups, battery));

        assertThat(updated).hasStatus(HttpStatus.OK);
        assertThat(updated)
                .bodyJson()
                .extractingPath("$.data.components[0].quantityPerSet")
                .isEqualTo(3);
    }

    @Test
    void MASTER_MANAGE가_없으면_만들기_수정_삭제는_403이고_조회는_된다() {
        UUID ups = fixtures.product(false);
        MvcTestResult created = fixtures.post(manager, BUNDLE, """
                {"bundleCode":"%s","bundleName":"권한","components":[{"productId":"%s","quantityPerSet":1}]}
                """.formatted(newCode("B"), ups));
        String id = read(created, "$.data.id");

        assertThat(fixtures.post(viewer, BUNDLE, """
                {"bundleCode":"%s","bundleName":"x","components":[]}""".formatted(newCode("B")))).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(patch(viewer, id, "{\"version\":0,\"bundleName\":\"x\"}")).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(delete(viewer, id, 0)).hasStatus(HttpStatus.FORBIDDEN);
        MvcTestResult detail = fixtures.get(viewer, BUNDLE + "/{id}", id);
        assertThat(detail).hasStatus(HttpStatus.OK);
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.components[0].product.id")
                .isEqualTo(ups.toString());
    }

    private MvcTestResult patch(Cookie session, String id, String body) {
        return mvc.patch()
                .uri(BUNDLE + "/{id}", id)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private MvcTestResult delete(Cookie session, String id, int version) {
        return mvc.delete()
                .uri(BUNDLE + "/{id}", id)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":" + version + "}")
                .exchange();
    }
}
