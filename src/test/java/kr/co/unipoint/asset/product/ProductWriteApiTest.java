package kr.co.unipoint.asset.product;

import static kr.co.unipoint.asset.support.TestLogins.xsrf;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.UUID;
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

/** 제품 등록·수정·삭제 (API 목록 "제품 등록", "제품 수정"(확정 전), "제품 삭제", INV-79, #78). {@code PRODUCT_MANAGE}. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ProductWriteApiTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    TestLogins logins;
    ProductFixtures fixtures;
    Cookie manager;
    UUID category;

    @BeforeEach
    void setUp() {
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        fixtures = new ProductFixtures(jdbc);
        manager = logins.loginWithPermissions("PRODUCT_MANAGE");
        category = fixtures.category(true);
    }

    @Test
    void 등록한다_앞자리_0을_지키고_단위는_EA_시리얼_관리는_false_빈_선택_항목은_값_없음() {
        String itemCode = "00" + ProductFixtures.newCode("");

        MvcTestResult result = post(manager, "/api/v1/product", """
                {"itemCode":"%s","productName":"Liebert GXT5 3kVA","categoryId":"%s",
                 "modelName":"GXT5-3000","manufacturer":"Vertiv","note":"  "}
                """.formatted(itemCode, category));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.itemCode").isEqualTo(itemCode);
        assertThat(result).bodyJson().extractingPath("$.data.unit").isEqualTo("EA");
        assertThat(result).bodyJson().extractingPath("$.data.serialManaged").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.data.isActive").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.data.hasHistory").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.data.note").isNull();
        assertThat(result).bodyJson().extractingPath("$.data.category.id").isEqualTo(category.toString());
    }

    @Test
    void 삭제된_제품의_Item_Code와도_겹치면_400_PRODUCT_ITEM_CODE_DUPLICATE() {
        String live = ProductFixtures.newCode("L");
        String deleted = ProductFixtures.newCode("D");
        fixtures.product(live, "있음", null, category);
        fixtures.set(fixtures.product(deleted, "지움", null, category), "deleted_at = now(), deleted_by = uuidv7()");

        for (String itemCode : List.of(live, deleted)) {
            MvcTestResult result = post(manager, "/api/v1/product", body(itemCode, category));

            assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
            assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("PRODUCT_ITEM_CODE_DUPLICATE");
        }
    }

    @Test
    void 사용_중지된_품목군이면_400_PRODUCT_CATEGORY_INACTIVE_없는_품목군이면_VALIDATION_FAILED() {
        MvcTestResult inactive =
                post(manager, "/api/v1/product", body(ProductFixtures.newCode("I"), fixtures.category(false)));
        MvcTestResult missing = post(manager, "/api/v1/product", body(ProductFixtures.newCode("M"), UUID.randomUUID()));

        assertThat(inactive).bodyJson().extractingPath("$.code").isEqualTo("PRODUCT_CATEGORY_INACTIVE");
        assertThat(missing).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(missing).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("categoryId");
    }

    @Test
    void 필수_항목이_비었거나_길면_400_VALIDATION_FAILED() {
        List<String> bodies = List.of(
                "{\"itemCode\":\" \",\"productName\":\"p\",\"categoryId\":\"" + category + "\"}",
                "{\"itemCode\":\"" + "A".repeat(51) + "\",\"productName\":\"p\",\"categoryId\":\"" + category + "\"}",
                "{\"itemCode\":\"X1\",\"productName\":\"\",\"categoryId\":\"" + category + "\"}",
                "{\"itemCode\":\"X1\",\"productName\":\"p\"}");

        for (String body : bodies) {
            MvcTestResult result = post(manager, "/api/v1/product", body);

            assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
            assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
        }
    }

    @Test
    void PRODUCT_MANAGE가_없으면_등록_수정_삭제는_403() {
        Cookie other = logins.loginWithPermissions("MASTER_MANAGE", "RECORD_CORRECT");
        UUID id = fixtures.product(ProductFixtures.newCode("P"), "막힘", null, category);

        assertThat(post(other, "/api/v1/product", body(ProductFixtures.newCode("N"), category)))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(patch(other, id, "{\"version\":0,\"productName\":\"바꿈\"}")).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(delete(other, id, 0)).hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void 보낸_항목만_바꾸고_빈_문자열은_비운다_Item_Code를_바꾸면_변경_이력에_남는다() {
        String oldCode = ProductFixtures.newCode("O");
        String newCode = ProductFixtures.newCode("N");
        UUID id = fixtures.product(oldCode, "원래 이름", "원래 모델", category);
        UUID newCategory = fixtures.category(true);

        MvcTestResult result = patch(manager, id, """
                {"version":0,"itemCode":"%s","modelName":"","categoryId":"%s","serialManaged":true}
                """.formatted(newCode, newCategory));

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data.itemCode").isEqualTo(newCode);
        assertThat(result).bodyJson().extractingPath("$.data.productName").isEqualTo("원래 이름");
        assertThat(result).bodyJson().extractingPath("$.data.modelName").isNull();
        assertThat(result).bodyJson().extractingPath("$.data.category.id").isEqualTo(newCategory.toString());
        assertThat(result).bodyJson().extractingPath("$.data.serialManaged").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.data.version").isEqualTo(1);
        // 같은 요청에서 바꾼 시리얼 관리도 남는다(MS10).
        assertThat(changes(id))
                .containsExactlyInAnyOrder(
                        "itemCode:" + oldCode + ">" + newCode + ":null", "serialManaged:false>true:null");
    }

    @Test
    void 받은_version이_다르면_409_VERSION_CONFLICT() {
        UUID id = fixtures.product(ProductFixtures.newCode("V"), "버전", null, category);
        fixtures.set(id, "version = 3");

        assertThat(patch(manager, id, "{\"version\":2,\"productName\":\"늦음\"}")).hasStatus(HttpStatus.CONFLICT);
        assertThat(delete(manager, id, 2)).hasStatus(HttpStatus.CONFLICT);
        assertThat(patch(manager, id, "{\"productName\":\"버전 없음\"}")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void 이력_있는_제품의_시리얼_관리_변경은_400_PRODUCT_SERIAL_LOCKED() {
        UUID id = fixtures.product(ProductFixtures.newCode("S"), "시리얼", null, category);
        fixtures.giveHistory(id);

        MvcTestResult result = patch(manager, id, "{\"version\":0,\"serialManaged\":true}");

        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("PRODUCT_SERIAL_LOCKED");
        assertThat(patch(manager, id, "{\"version\":0,\"serialManaged\":false,\"productName\":\"이름은 됨\"}"))
                .hasStatus(HttpStatus.OK);
    }

    @Test
    void MS10_제품명과_시리얼_관리를_바꾸면_변경_이력에_남는다() {
        UUID id = fixtures.product(ProductFixtures.newCode("N"), "옛 이름", null, category);

        assertThat(patch(manager, id, "{\"version\":0,\"productName\":\"새 이름\",\"serialManaged\":true}"))
                .hasStatus(HttpStatus.OK);

        assertThat(changes(id))
                .containsExactlyInAnyOrder("productName:옛 이름>새 이름:null", "serialManaged:false>true:null");
    }

    @Test
    void 이력_있는_제품의_Item_Code_변경은_RECORD_CORRECT와_사유가_필요하다() {
        String oldCode = ProductFixtures.newCode("H");
        String newCode = ProductFixtures.newCode("R");
        UUID id = fixtures.product(oldCode, "이력", null, category);
        fixtures.giveHistory(id);
        Cookie corrector = logins.loginWithPermissions("PRODUCT_MANAGE", "RECORD_CORRECT");
        String change = "{\"version\":0,\"itemCode\":\"" + newCode + "\"";

        assertThat(patch(manager, id, change + ",\"reason\":\"오타\"}")).hasStatus(HttpStatus.FORBIDDEN);
        MvcTestResult noReason = patch(corrector, id, change + ",\"reason\":\" \"}");
        assertThat(noReason).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(noReason).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("reason");

        assertThat(patch(corrector, id, change + ",\"reason\":\"오타\"}")).hasStatus(HttpStatus.OK);
        assertThat(changes(id)).containsExactly("itemCode:" + oldCode + ">" + newCode + ":오타");
    }

    @Test
    void CP12_이력_있는_제품의_단위_변경은_RECORD_CORRECT와_사유가_필요하고_변경_이력에_남는다() {
        UUID id = fixtures.product(ProductFixtures.newCode("U"), "단위", null, category);
        fixtures.giveHistory(id);
        Cookie corrector = logins.loginWithPermissions("PRODUCT_MANAGE", "RECORD_CORRECT");

        assertThat(patch(manager, id, "{\"version\":0,\"unit\":\"BOX\",\"reason\":\"표기\"}"))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(patch(corrector, id, "{\"version\":0,\"unit\":\"BOX\"}")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(patch(manager, id, "{\"version\":0,\"unit\":\"EA\",\"productName\":\"같은 단위\"}"))
                .hasStatus(HttpStatus.OK);

        assertThat(patch(corrector, id, "{\"version\":1,\"unit\":\"BOX\",\"reason\":\"표기\"}"))
                .hasStatus(HttpStatus.OK);
        assertThat(changes(id)).contains("unit:EA>BOX:표기");
    }

    @Test
    void 이력_없는_제품을_지우면_목록에서_빠지고_Item_Code는_다시_쓸_수_없다() {
        String itemCode = ProductFixtures.newCode("X");
        UUID id = fixtures.product(itemCode, "지울 것", null, category);

        assertThat(delete(manager, id, 0)).hasStatus(HttpStatus.OK);

        assertThat(mvc.get().uri("/api/v1/product/{id}", id).cookie(manager).exchange())
                .hasStatus(HttpStatus.NOT_FOUND);
        assertThat(post(manager, "/api/v1/product", body(itemCode, category)))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("PRODUCT_ITEM_CODE_DUPLICATE");
    }

    @Test
    void 이력_있는_제품은_지울_수_없다_400_PRODUCT_HAS_HISTORY() {
        UUID id = fixtures.product(ProductFixtures.newCode("Y"), "이력", null, category);
        fixtures.giveHistory(id);

        MvcTestResult result = delete(manager, id, 0);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("PRODUCT_HAS_HISTORY");
    }

    @Test
    void 삭제된_구성_묶음만_가리키면_이력이_아니라_지운다() {
        UUID id = fixtures.product(ProductFixtures.newCode("Y"), "지운 묶음", null, category);
        UUID bundleId = fixtures.bundle(id);
        jdbc.sql("UPDATE product.bundles SET deleted_at = now() WHERE id = :id")
                .param("id", bundleId)
                .update();

        assertThat(delete(manager, id, 0)).hasStatus(HttpStatus.OK);
    }

    private String body(String itemCode, UUID categoryId) {
        return "{\"itemCode\":\"" + itemCode + "\",\"productName\":\"시험\",\"categoryId\":\"" + categoryId + "\"}";
    }

    /** "필드:이전>새:사유" 최신순. */
    private List<String> changes(UUID id) {
        return jdbc.sql("""
                        SELECT field_name || ':' || old_value || '>' || new_value || ':' || COALESCE(reason, 'null')
                        FROM product.product_changes WHERE product_id = :id ORDER BY changed_at DESC, id DESC
                        """).param("id", id).query(String.class).list();
    }

    private MvcTestResult post(Cookie session, String uri, String body) {
        return mvc.post()
                .uri(uri)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private MvcTestResult patch(Cookie session, UUID id, String body) {
        return mvc.patch()
                .uri("/api/v1/product/{id}", id)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private MvcTestResult delete(Cookie session, UUID id, int version) {
        return mvc.delete()
                .uri("/api/v1/product/{id}", id)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":" + version + "}")
                .exchange();
    }
}
