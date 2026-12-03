package kr.co.unipoint.asset.product;

import static kr.co.unipoint.asset.support.TestLogins.xsrf;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.util.Collection;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import kr.co.unipoint.asset.product.api.ProductOpenUsage;
import kr.co.unipoint.asset.product.api.ProductUsage;
import kr.co.unipoint.asset.support.TestLogins;
import kr.co.unipoint.asset.support.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 제품 사용 중지·다시 사용·변경 이력 (API 목록 "제품 사용 중지", "제품 다시 사용", "제품 변경 이력", INV-70·72). 사용 중지·다시 사용은 {@code
 * MASTER_MANAGE}, 이력은 {@code AUDIT_VIEW}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, ProductActivationApiTest.StockLeft.class})
class ProductActivationApiTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    TestLogins logins;
    ProductFixtures fixtures;
    Cookie master;

    @BeforeEach
    void setUp() {
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        fixtures = new ProductFixtures(jdbc);
        master = logins.loginWithPermissions("MASTER_MANAGE", "AUDIT_VIEW");
    }

    @Test
    void INV72_사용_중지하고_다시_켜면_변경_이력에_두_줄이_최신순으로_남는다() {
        UUID id = fixtures.product(ProductFixtures.newCode("A"), "켜고 끄기", null, fixtures.category(true));

        MvcTestResult off = post(master, id, "deactivate", 0);
        assertThat(off).hasStatus(HttpStatus.OK);
        assertThat(off).bodyJson().extractingPath("$.data.isActive").isEqualTo(false);
        MvcTestResult on = post(master, id, "activate", 1);
        assertThat(on).bodyJson().extractingPath("$.data.isActive").isEqualTo(true);

        MvcTestResult changes =
                mvc.get().uri("/api/v1/product/{id}/change", id).cookie(master).exchange();
        assertThat(changes).hasStatus(HttpStatus.OK);
        assertThat(changes).bodyJson().extractingPath("$.data.totalCount").isEqualTo(2);
        assertThat(changes)
                .bodyJson()
                .extractingPath("$.data.items[0].newValue")
                .isEqualTo("true");
        assertThat(changes)
                .bodyJson()
                .extractingPath("$.data.items[1].fieldName")
                .isEqualTo("isActive");
        assertThat(changes)
                .bodyJson()
                .extractingPath("$.data.items[1].newValue")
                .isEqualTo("false");
        assertThat(changes)
                .bodyJson()
                .extractingPath("$.data.items[1].changedBy.name")
                .isEqualTo("테스트");
    }

    @Test
    void 이미_그_상태면_그대로_두고_이력을_남기지_않는다() {
        UUID id = fixtures.product(ProductFixtures.newCode("S"), "그대로", null, fixtures.category(true));

        assertThat(post(master, id, "activate", 0)).hasStatus(HttpStatus.OK);
        assertThat(fixtures.version(id)).isZero();
    }

    @Test
    void 품목군이_사용_중지면_다시_켤_수_없다_400_PRODUCT_CATEGORY_INACTIVE() {
        UUID category = fixtures.category(true);
        UUID id = fixtures.product(ProductFixtures.newCode("C"), "품목군 꺼짐", null, category);
        fixtures.set(id, "is_active = false");
        jdbc.sql("UPDATE product.product_categories SET is_active = false WHERE id = :id")
                .param("id", category)
                .update();

        MvcTestResult result = post(master, id, "activate", 0);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("PRODUCT_CATEGORY_INACTIVE");
    }

    @Test
    void INV71_남은_재고가_있으면_400_PRODUCT_IN_USE_details에_남은_양() {
        UUID id = fixtures.product(ProductFixtures.newCode("U"), "재고 있음", null, fixtures.category(true));
        StockLeft.PRODUCTS.add(id);

        MvcTestResult result = post(master, id, "deactivate", 0);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("PRODUCT_IN_USE");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.details.stockQuantity")
                .isEqualTo(2);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.details.openLoanQuantity")
                .isEqualTo(0);
        assertThat(fixtures.version(id)).isZero();
    }

    @Test
    void 권한이_없으면_403_version이_다르면_409() {
        UUID id = fixtures.product(ProductFixtures.newCode("F"), "막힘", null, fixtures.category(true));
        Cookie productManager = logins.loginWithPermissions("PRODUCT_MANAGE");

        assertThat(post(productManager, id, "deactivate", 0)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.get()
                        .uri("/api/v1/product/{id}/change", id)
                        .cookie(productManager)
                        .exchange())
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(post(master, id, "deactivate", 5)).hasStatus(HttpStatus.CONFLICT);
    }

    /** 재고를 가진 모듈(inventory)이 아직 없어서, 정해 둔 제품에 재고 2가 남은 것처럼 답하는 구현을 넣는다. */
    @TestConfiguration
    static class StockLeft implements ProductUsage {

        static final Set<UUID> PRODUCTS = ConcurrentHashMap.newKeySet();

        @Override
        public Set<UUID> withHistory(Collection<UUID> productIds) {
            return Set.of();
        }

        @Override
        public ProductOpenUsage openUsage(UUID productId) {
            return PRODUCTS.contains(productId) ? new ProductOpenUsage(2, 0, 0, 0) : ProductOpenUsage.NONE;
        }
    }

    private MvcTestResult post(Cookie session, UUID id, String action, int version) {
        return mvc.post()
                .uri("/api/v1/product/{id}/" + action, id)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":" + version + "}")
                .exchange();
    }
}
