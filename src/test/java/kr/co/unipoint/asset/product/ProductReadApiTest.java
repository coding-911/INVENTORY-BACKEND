package kr.co.unipoint.asset.product;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** 제품 목록·상세 (API 목록 "제품 목록", "제품 상세"). 로그인한 누구나 본다. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ProductReadApiTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    ProductFixtures fixtures;
    Cookie anyone;

    @BeforeEach
    void setUp() {
        fixtures = new ProductFixtures(jdbc);
        anyone = new TestLogins(mvc, jdbc, passwordEncoder).loginWithPermissions();
    }

    @Test
    void 검색어는_Item_Code_제품명_모델명에서_찾고_기본은_Item_Code_순이다() {
        String tag = ProductFixtures.newCode("K");
        UUID category = fixtures.category(true);
        UUID byModel = fixtures.product("Z" + ProductFixtures.newCode(""), "모델로 찾음", tag + "-M", category);
        UUID byCode = fixtures.product("0" + tag, "코드로 찾음", null, category);
        UUID byName = fixtures.product("Y" + ProductFixtures.newCode(""), "이름 " + tag.toLowerCase(), null, category);
        fixtures.product("X" + ProductFixtures.newCode(""), "안 나옴", null, category);

        MvcTestResult result = list("keyword=" + tag);

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data.totalCount").isEqualTo(3);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.items[*].id")
                .asArray()
                .containsExactly(byCode.toString(), byName.toString(), byModel.toString());
    }

    @Test
    void 품목군_여러_개_사용_여부_시리얼_관리로_필터하고_삭제된_제품은_빠진다() {
        String tag = ProductFixtures.newCode("F");
        UUID first = fixtures.category(true);
        UUID second = fixtures.category(true);
        UUID other = fixtures.category(true);
        UUID a = fixtures.product(tag + "A", "a", null, first);
        UUID b = fixtures.product(tag + "B", "b", null, second);
        fixtures.product(tag + "C", "c", null, other);
        UUID deleted = fixtures.product(tag + "D", "d", null, first);
        fixtures.set(deleted, "deleted_at = now(), deleted_by = uuidv7()");
        fixtures.set(b, "is_active = false, serial_managed = true");

        assertThat(list("keyword=" + tag + "&categoryId=" + first + "&categoryId=" + second))
                .bodyJson()
                .extractingPath("$.data.items[*].id")
                .asArray()
                .containsExactly(a.toString(), b.toString());
        assertThat(list("keyword=" + tag + "&isActive=false"))
                .bodyJson()
                .extractingPath("$.data.items[*].id")
                .asArray()
                .containsExactly(b.toString());
        assertThat(list("keyword=" + tag + "&serialManaged=false&sort=itemCode,desc"))
                .bodyJson()
                .extractingPath("$.data.items[*].itemCode")
                .asArray()
                .containsExactly(tag + "C", tag + "A");
    }

    @Test
    void 정할_수_없는_정렬_항목은_400() {
        MvcTestResult result = list("sort=note");

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("NOT_SORTABLE");
    }

    @Test
    void 상세는_품목군과_이력_여부를_준다() {
        UUID category = fixtures.category(true);
        String itemCode = "0" + ProductFixtures.newCode("");
        UUID id = fixtures.product(itemCode, "상세", "M-1", category);

        MvcTestResult before = get(id);

        assertThat(before).hasStatus(HttpStatus.OK);
        assertThat(before).bodyJson().extractingPath("$.data.itemCode").isEqualTo(itemCode);
        assertThat(before).bodyJson().extractingPath("$.data.category.id").isEqualTo(category.toString());
        assertThat(before).bodyJson().extractingPath("$.data.unit").isEqualTo("EA");
        assertThat(before).bodyJson().extractingPath("$.data.isActive").isEqualTo(true);
        assertThat(before).bodyJson().extractingPath("$.data.hasHistory").isEqualTo(false);
        assertThat(before).bodyJson().extractingPath("$.data.version").isEqualTo(0);

        fixtures.giveHistory(id);

        assertThat(get(id)).bodyJson().extractingPath("$.data.hasHistory").isEqualTo(true);
        assertThat(list("keyword=" + itemCode))
                .bodyJson()
                .extractingPath("$.data.items[0].hasHistory")
                .isEqualTo(true);
    }

    @Test
    void 없거나_삭제된_제품은_404() {
        UUID deleted = fixtures.product(ProductFixtures.newCode("D"), "지움", null, fixtures.category(true));
        fixtures.set(deleted, "deleted_at = now(), deleted_by = uuidv7()");

        assertThat(get(deleted)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(get(UUID.randomUUID())).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void 로그인하지_않으면_401() {
        assertThat(mvc.get().uri("/api/v1/product").exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    private MvcTestResult list(String query) {
        return mvc.get().uri("/api/v1/product?" + query).cookie(anyone).exchange();
    }

    private MvcTestResult get(UUID id) {
        return mvc.get().uri("/api/v1/product/{id}", id).cookie(anyone).exchange();
    }
}
