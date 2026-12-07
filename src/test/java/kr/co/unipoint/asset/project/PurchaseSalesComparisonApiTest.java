package kr.co.unipoint.asset.project;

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

/** 매입·매출 비교와 한쪽에만 있는 품목 복사 (API 목록 "매입·매출 비교", PRJ-04). 복사는 {@code DOCUMENT_MANAGE}. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PurchaseSalesComparisonApiTest {

    private static final String BASE = "/api/v1/project/{id}/purchase-sales-comparison";

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    TestLogins logins;
    ProjectFixtures fixtures;
    Cookie manager;
    UUID project;
    UUID partner;
    UUID productA;
    UUID productB;
    UUID productC;
    UUID purchase;
    UUID preOrder;
    UUID sales;
    UUID purchaseLineA;
    UUID purchaseLineB;

    /**
     * 매입 A 5·B 2, 선발주 A 1(1개 마감 → 0, 비교에서 빠짐)·A 1, 매출 A 6·C 3. 취소된 매입 B 10과 삭제된 매출 B 2는 보지 않는다. 결과: A 같음, B 매입에만,
     * C 매출에만.
     */
    @BeforeEach
    void setUp() {
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        fixtures = new ProjectFixtures(mvc, jdbc);
        manager = logins.loginWithPermissions("DOCUMENT_MANAGE");
        project = fixtures.project("ACTIVE");
        partner = fixtures.partner(true);
        productA = fixtures.product(true);
        productB = fixtures.product(true);
        productC = fixtures.product(true);

        purchase = fixtures.document(project, "PURCHASE", partner, "CONFIRMED", ProjectFixtures.newTag("PO-"));
        purchaseLineA = fixtures.line(purchase, 1, productA, 5);
        purchaseLineB = fixtures.line(purchase, 2, productB, 2);
        preOrder = fixtures.document(project, "PRE_ORDER", partner, "CONFIRMED", ProjectFixtures.newTag("PR-"));
        fixtures.set("trade_lines", fixtures.line(preOrder, 1, productA, 1), "closed_quantity = 1, closed_at = now()");
        fixtures.line(preOrder, 2, productA, 1);
        sales = fixtures.document(project, "SALES", partner, "CONFIRMED", ProjectFixtures.newTag("SO-"));
        fixtures.line(sales, 1, productA, 6);
        fixtures.line(sales, 2, productC, 3);
        UUID cancelled = fixtures.document(project, "PURCHASE", partner, "CANCELLED", null);
        fixtures.line(cancelled, 1, productB, 10);
        UUID deleted = fixtures.document(project, "SALES", partner, "DRAFT", null);
        fixtures.line(deleted, 1, productB, 2);
        fixtures.set("trade_documents", deleted, "deleted_at = now(), deleted_by = uuidv7()");
    }

    @Test
    void 제품별로_매입_매출_수량을_맞춰_본다() {
        MvcTestResult result = fixtures.get(manager, BASE, project);

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data.items").asArray().hasSize(3);
        assertThat(result)
                .bodyJson()
                .extractingPath(item(productA) + ".result")
                .asArray()
                .containsExactly("MATCH");
        assertThat(result)
                .bodyJson()
                .extractingPath(item(productA) + ".purchaseQuantity")
                .asArray()
                .containsExactly(6);
        assertThat(result)
                .bodyJson()
                .extractingPath(item(productA) + ".purchaseLines[*].document.tradeType")
                .asArray()
                .containsExactlyInAnyOrder("PURCHASE", "PRE_ORDER");
        assertThat(result)
                .bodyJson()
                .extractingPath(item(productB) + ".result")
                .asArray()
                .containsExactly("PURCHASE_ONLY");
        assertThat(result)
                .bodyJson()
                .extractingPath(item(productB) + ".unsoldQuantity")
                .asArray()
                .containsExactly(2);
        assertThat(result)
                .bodyJson()
                .extractingPath(item(productC) + ".result")
                .asArray()
                .containsExactly("SALES_ONLY");
        assertThat(result)
                .bodyJson()
                .extractingPath(item(productC) + ".shortQuantity")
                .asArray()
                .containsExactly(3);
    }

    @Test
    void 다른_것만_보거나_문서를_골라_비교한다() {
        MvcTestResult diffOnly = fixtures.get(manager, BASE + "?diffOnly=true", project);
        MvcTestResult onePurchase = fixtures.get(manager, BASE + "?purchaseDocumentId=" + purchase, project);
        MvcTestResult wrongSide = fixtures.get(manager, BASE + "?salesDocumentId=" + purchase, project);
        MvcTestResult otherProject =
                fixtures.get(manager, BASE + "?purchaseDocumentId=" + purchase, fixtures.project("ACTIVE"));

        assertThat(diffOnly)
                .bodyJson()
                .extractingPath("$.data.items[*].product.id")
                .asArray()
                .containsExactlyInAnyOrder(productB.toString(), productC.toString());
        assertThat(onePurchase)
                .bodyJson()
                .extractingPath(item(productA) + ".result")
                .asArray()
                .containsExactly("QUANTITY_DIFF");
        assertThat(onePurchase)
                .bodyJson()
                .extractingPath(item(productA) + ".shortQuantity")
                .asArray()
                .containsExactly(1);
        assertThat(wrongSide)
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("salesDocumentId");
        assertThat(otherProject)
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("purchaseDocumentId");
        assertThat(fixtures.get(manager, BASE, UUID.randomUUID())).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void 매입에만_있는_품목을_확정_매출_문서로_복사하고_이력에_남긴다() {
        MvcTestResult result = copy(manager, purchaseLineB, sales, 0);

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result)
                .bodyJson()
                .extractingPath(item(productB) + ".result")
                .asArray()
                .containsExactly("MATCH");
        assertThat(result)
                .bodyJson()
                .extractingPath(item(productB) + ".salesLines[0].lineNo")
                .asArray()
                .containsExactly(3);
        assertThat(jdbc.sql("SELECT field_name FROM project.trade_document_changes WHERE document_id = :id")
                        .param("id", sales)
                        .query(String.class)
                        .list())
                .containsExactly("lineAdded");
    }

    @Test
    void 대상_문서에_같은_제품이_있거나_같은_쪽_품목이면_400() {
        MvcTestResult duplicate = copy(manager, purchaseLineA, sales, 0);
        MvcTestResult sameSide = copy(manager, purchaseLineB, preOrder, 0);
        MvcTestResult stale = copy(manager, purchaseLineB, sales, 9);

        assertThat(duplicate).bodyJson().extractingPath("$.code").isEqualTo("TRADE_LINE_DUPLICATE_PRODUCT");
        assertThat(duplicate).bodyJson().extractingPath("$.data.details.lineNo").isEqualTo(1);
        assertThat(sameSide).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("SAME_SIDE");
        assertThat(stale).hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void DOCUMENT_MANAGE가_없으면_복사는_403_비교는_된다() {
        Cookie viewer = logins.loginWithPermissions("STOCK_OPERATE");

        assertThat(copy(viewer, purchaseLineB, sales, 0)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.get(viewer, BASE, project)).hasStatus(HttpStatus.OK);
    }

    private MvcTestResult copy(Cookie session, UUID lineId, UUID target, int version) {
        return fixtures.post(session, BASE + "/copy-line", """
                {"sourceLineIds":["%s"],"targetDocumentId":"%s","targetVersion":%d}
                """.formatted(lineId, target, version), project);
    }

    private static String item(UUID productId) {
        return "$.data.items[?(@.product.id == '" + productId + "')]";
    }
}
