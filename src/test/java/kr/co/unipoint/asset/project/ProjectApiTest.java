package kr.co.unipoint.asset.project;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import kr.co.unipoint.asset.partner.api.PartnerUsage;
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

/** 프로젝트 목록·상세·만들기·수정·삭제 (API 목록 "프로젝트 …", INV-65·66). 쓰기는 {@code DOCUMENT_MANAGE}. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ProjectApiTest {

    private static final String BASE = "/api/v1/project";

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    List<PartnerUsage> partnerUsages;

    ProjectFixtures fixtures;
    Cookie manager;

    @BeforeEach
    void setUp() {
        TestLogins logins = new TestLogins(mvc, jdbc, passwordEncoder);
        fixtures = new ProjectFixtures(mvc, jdbc);
        manager = logins.loginWithPermissions("DOCUMENT_MANAGE");
    }

    @Test
    void 진행_중으로_만들고_코드는_P_연도_일련번호다() {
        UUID customer = fixtures.partner(true);

        MvcTestResult result = fixtures.post(manager, BASE, """
                {"projectName":"서울 데이터센터","customerId":"%s","note":""}
                """.formatted(customer));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.projectCode")
                .asString()
                .matches("P-\\d{4}-\\d{6}");
        assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo("ACTIVE");
        assertThat(result).bodyJson().extractingPath("$.data.isStock").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.data.customer.id").isEqualTo(customer.toString());
        assertThat(result).bodyJson().extractingPath("$.data.note").isNull();
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.documents")
                .asArray()
                .isEmpty();
    }

    @Test
    void 동시에_만들어도_코드가_겹치지_않는다() throws Exception {
        int threads = 4;
        CountDownLatch start = new CountDownLatch(1);
        Callable<String> task = () -> {
            start.await();
            return fixtures.post(manager, BASE, "{\"projectName\":\"동시\"}")
                    .getResponse()
                    .getContentAsString();
        };
        List<Future<String>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(task));
            }
            start.countDown();
            Set<String> codes = new HashSet<>();
            for (Future<String> future : futures) {
                String body = future.get();
                assertThat(body).contains("\"projectCode\":\"P-");
                codes.add(body.replaceAll(".*\"projectCode\":\"([^\"]+)\".*", "$1"));
            }
            assertThat(codes).hasSize(threads);
        }
    }

    @Test
    void 고객사가_없거나_사용_중지면_400() {
        MvcTestResult missing =
                fixtures.post(manager, BASE, "{\"projectName\":\"x\",\"customerId\":\"" + UUID.randomUUID() + "\"}");
        MvcTestResult inactive = fixtures.post(
                manager, BASE, "{\"projectName\":\"x\",\"customerId\":\"" + fixtures.partner(false) + "\"}");

        assertThat(missing).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("NOT_FOUND");
        assertThat(inactive).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("INACTIVE");
    }

    @Test
    void DOCUMENT_MANAGE가_없으면_쓰기는_403_조회는_된다() {
        Cookie viewer = new TestLogins(mvc, jdbc, passwordEncoder).loginWithPermissions("STOCK_OPERATE");
        UUID id = fixtures.project("ACTIVE");

        assertThat(fixtures.post(viewer, BASE, "{\"projectName\":\"x\"}")).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.patch(viewer, BASE + "/{id}", "{\"version\":0}", id))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.delete(viewer, BASE + "/{id}", 0, id)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.get(viewer, BASE + "/{id}", id)).hasStatus(HttpStatus.OK);
    }

    @Test
    void 목록은_검색어_구분_상태_스탁_조건으로_찾고_구분은_취소된_문서를_세지_않는다() {
        String tag = ProjectFixtures.newTag("목록_");
        UUID purchase = fixtures.project("ACTIVE");
        UUID done = fixtures.project("COMPLETED");
        fixtures.set("projects", purchase, "project_name = '" + tag + "A'");
        fixtures.set("projects", done, "project_name = '" + tag + "B'");
        fixtures.document(purchase, fixtures.partner(true), "DRAFT", null);
        fixtures.document(done, fixtures.partner(true), "CANCELLED", null);

        MvcTestResult byKeyword = fixtures.get(manager, BASE + "?keyword=" + tag + "&sort=projectName");
        MvcTestResult byType = fixtures.get(manager, BASE + "?keyword=" + tag + "&tradeType=PURCHASE");
        MvcTestResult byStatus = fixtures.get(manager, BASE + "?keyword=" + tag + "&status=COMPLETED&status=CANCELLED");
        MvcTestResult noStock = fixtures.get(manager, BASE + "?keyword=STOCK&includeStock=false");
        MvcTestResult stock = fixtures.get(manager, BASE + "?keyword=STOCK");

        assertThat(byKeyword)
                .bodyJson()
                .extractingPath("$.data.items[*].id")
                .asArray()
                .containsExactly(purchase.toString(), done.toString());
        assertThat(byKeyword).bodyJson().doesNotHavePath("$.data.items[0].documents");
        assertThat(byKeyword).bodyJson().doesNotHavePath("$.data.items[0].documentCount");
        assertThat(byType)
                .bodyJson()
                .extractingPath("$.data.items[*].id")
                .asArray()
                .containsExactly(purchase.toString());
        assertThat(byStatus)
                .bodyJson()
                .extractingPath("$.data.items[*].id")
                .asArray()
                .containsExactly(done.toString());
        assertThat(noStock).bodyJson().extractingPath("$.data.items").asArray().isEmpty();
        assertThat(stock).bodyJson().extractingPath("$.data.items[0].isStock").isEqualTo(true);
    }

    @Test
    void 거래처로_찾으면_고객사이거나_그_거래처의_문서가_있는_프로젝트가_나온다() {
        UUID partner = fixtures.partner(true);
        UUID asCustomer = fixtures.project("ACTIVE");
        UUID withDocument = fixtures.project("ACTIVE");
        UUID deletedOnly = fixtures.project("ACTIVE");
        fixtures.set("projects", asCustomer, "customer_partner_id = '" + partner + "'");
        fixtures.document(withDocument, partner, "DRAFT", null);
        UUID gone = fixtures.document(deletedOnly, partner, "DRAFT", null);
        fixtures.set("trade_documents", gone, "deleted_at = now(), deleted_by = uuidv7()");

        MvcTestResult result = fixtures.get(manager, BASE + "?partnerId=" + partner + "&size=50");

        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.items[*].id")
                .asArray()
                .containsExactlyInAnyOrder(asCustomer.toString(), withDocument.toString());
    }

    @Test
    void 상세에_삭제되지_않은_문서가_나온다() {
        UUID id = fixtures.project("ACTIVE");
        UUID partner = fixtures.partner(true);
        UUID live = fixtures.document(id, partner, "CONFIRMED", ProjectFixtures.newTag("D"));
        UUID gone = fixtures.document(id, partner, "DRAFT", null);
        fixtures.set("trade_documents", gone, "deleted_at = now(), deleted_by = uuidv7()");

        MvcTestResult result = fixtures.get(manager, BASE + "/{id}", id);

        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.documents[*].id")
                .asArray()
                .containsExactly(live.toString());
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.documents[0].status")
                .isEqualTo("CONFIRMED");
    }

    @Test
    void 상세는_최신_문서_20건과_전체_문서_수를_준다() {
        UUID id = fixtures.project("ACTIVE");
        UUID partner = fixtures.partner(true);
        UUID oldest = fixtures.document(id, partner, "CONFIRMED", ProjectFixtures.newTag("D"));
        fixtures.set("trade_documents", oldest, "document_date = DATE '2020-01-01'");
        for (int i = 0; i < 20; i++) {
            fixtures.document(id, partner, "CONFIRMED", ProjectFixtures.newTag("D"));
        }

        MvcTestResult result = fixtures.get(manager, BASE + "/{id}", id);

        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.documents[*].id")
                .asArray()
                .hasSize(20)
                .doesNotContain(oldest.toString());
        assertThat(result).bodyJson().extractingPath("$.data.documentCount").isEqualTo(21);
        assertThat(fixtures.get(manager, "/api/v1/dashboard/project/{id}/progress", id))
                .bodyJson()
                .extractingPath("$.data.documents[*].id")
                .asArray()
                .hasSize(20)
                .doesNotContain(oldest.toString());
    }

    @Test
    void 이름_고객사_메모를_고치고_version이_다르면_409() {
        UUID id = fixtures.project("ACTIVE");
        UUID customer = fixtures.partner(true);

        MvcTestResult result = fixtures.patch(manager, BASE + "/{id}", """
                {"version":0,"projectName":"바뀐 이름","customerId":"%s","note":"메모"}
                """.formatted(customer), id);

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data.projectName").isEqualTo("바뀐 이름");
        assertThat(result).bodyJson().extractingPath("$.data.customer.id").isEqualTo(customer.toString());
        assertThat(result).bodyJson().extractingPath("$.data.version").isEqualTo(1);
        assertThat(fixtures.patch(manager, BASE + "/{id}", "{\"version\":0,\"note\":\"늦음\"}", id))
                .hasStatus(HttpStatus.CONFLICT);
        assertThat(fixtures.patch(manager, BASE + "/{id}", "{\"version\":1,\"projectName\":\" \"}", id))
                .hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void INV65_스탁_프로젝트는_상태를_바꾸거나_지울_수_없고_이름은_고칠_수_있다() {
        UUID stock = fixtures.stockProject();
        int version = fixtures.version("projects", stock);

        MvcTestResult status = fixtures.patch(
                manager, BASE + "/{id}", "{\"version\":" + version + ",\"status\":\"COMPLETED\"}", stock);
        MvcTestResult delete = fixtures.delete(manager, BASE + "/{id}", version, stock);
        MvcTestResult note =
                fixtures.patch(manager, BASE + "/{id}", "{\"version\":" + version + ",\"note\":\"상시\"}", stock);

        assertThat(status).bodyJson().extractingPath("$.code").isEqualTo("PROJECT_STOCK_PROTECTED");
        assertThat(delete).bodyJson().extractingPath("$.code").isEqualTo("PROJECT_STOCK_PROTECTED");
        assertThat(note).hasStatus(HttpStatus.OK);
        fixtures.set("projects", stock, "note = NULL");
    }

    @Test
    void INV66_작성_중이나_확정_문서가_있으면_완료할_수_없다() {
        UUID id = fixtures.project("ACTIVE");
        UUID document = fixtures.document(id, fixtures.partner(true), "CONFIRMED", null);

        MvcTestResult blocked = fixtures.patch(manager, BASE + "/{id}", "{\"version\":0,\"status\":\"COMPLETED\"}", id);
        fixtures.set("trade_documents", document, "status = 'COMPLETED'");
        MvcTestResult completed =
                fixtures.patch(manager, BASE + "/{id}", "{\"version\":0,\"status\":\"COMPLETED\"}", id);
        MvcTestResult reopened = fixtures.patch(manager, BASE + "/{id}", "{\"version\":1,\"status\":\"ACTIVE\"}", id);

        assertThat(blocked).bodyJson().extractingPath("$.code").isEqualTo("PROJECT_STATUS_BLOCKED");
        assertThat(completed).bodyJson().extractingPath("$.data.status").isEqualTo("COMPLETED");
        assertThat(reopened).bodyJson().extractingPath("$.data.status").isEqualTo("ACTIVE");
    }

    @Test
    void INV66_취소되지_않은_문서가_있으면_취소할_수_없다_삭제된_문서는_보지_않는다() {
        UUID id = fixtures.project("ACTIVE");
        UUID partner = fixtures.partner(true);
        UUID completed = fixtures.document(id, partner, "COMPLETED", null);
        UUID gone = fixtures.document(id, partner, "DRAFT", null);
        fixtures.set("trade_documents", gone, "deleted_at = now(), deleted_by = uuidv7()");

        MvcTestResult blocked = fixtures.patch(manager, BASE + "/{id}", "{\"version\":0,\"status\":\"CANCELLED\"}", id);
        fixtures.set("trade_documents", completed, "status = 'CANCELLED'");
        MvcTestResult cancelled =
                fixtures.patch(manager, BASE + "/{id}", "{\"version\":0,\"status\":\"CANCELLED\"}", id);

        assertThat(blocked).bodyJson().extractingPath("$.code").isEqualTo("PROJECT_STATUS_BLOCKED");
        assertThat(cancelled).bodyJson().extractingPath("$.data.status").isEqualTo("CANCELLED");
    }

    @Test
    void 문서가_없으면_지우고_삭제된_문서라도_있으면_400_PROJECT_HAS_DOCUMENTS() {
        UUID empty = fixtures.project("ACTIVE");
        UUID used = fixtures.project("ACTIVE");
        UUID gone = fixtures.document(used, fixtures.partner(true), "DRAFT", null);
        fixtures.set("trade_documents", gone, "deleted_at = now(), deleted_by = uuidv7()");

        assertThat(fixtures.delete(manager, BASE + "/{id}", 0, empty)).hasStatus(HttpStatus.OK);
        assertThat(fixtures.get(manager, BASE + "/{id}", empty)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(fixtures.delete(manager, BASE + "/{id}", 0, used))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("PROJECT_HAS_DOCUMENTS");
        assertThat(fixtures.delete(manager, BASE + "/{id}", 0, UUID.randomUUID()))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void 프로젝트_고객사나_거래_문서의_거래처는_거래처_이력이다() {
        UUID customer = fixtures.partner(true);
        UUID supplier = fixtures.partner(true);
        UUID deletedOnly = fixtures.partner(true);
        UUID project = fixtures.project("ACTIVE");
        fixtures.set("projects", project, "customer_partner_id = '" + customer + "'");
        fixtures.document(project, supplier, "DRAFT", null);
        UUID gone = fixtures.document(project, deletedOnly, "DRAFT", null);
        fixtures.set("trade_documents", gone, "deleted_at = now(), deleted_by = uuidv7()");

        assertThat(hasHistory(customer)).isTrue();
        assertThat(hasHistory(supplier)).isTrue();
        assertThat(hasHistory(deletedOnly)).isFalse();
    }

    private boolean hasHistory(UUID partnerId) {
        return partnerUsages.stream().anyMatch(usage -> usage.hasHistory(partnerId));
    }
}
