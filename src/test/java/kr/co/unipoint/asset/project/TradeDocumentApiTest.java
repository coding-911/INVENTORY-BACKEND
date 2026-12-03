package kr.co.unipoint.asset.project;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.product.api.ProductUsage;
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

/** 거래 문서 목록·상세·등록·수정·삭제·확정 (API 목록 "거래 문서 …", INV-31·55·70). 쓰기는 {@code DOCUMENT_MANAGE}. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TradeDocumentApiTest {

    private static final String BASE = "/api/v1/project/trade-document";

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    List<ProductUsage> productUsages;

    TestLogins logins;
    ProjectFixtures fixtures;
    Cookie manager;
    UUID project;
    UUID partner;
    UUID product;

    @BeforeEach
    void setUp() {
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        fixtures = new ProjectFixtures(mvc, jdbc);
        manager = logins.loginWithPermissions("DOCUMENT_MANAGE");
        project = fixtures.project("ACTIVE");
        partner = fixtures.partner(true);
        product = fixtures.product(true);
    }

    @Test
    void 품목과_함께_작성_중으로_등록한다() {
        UUID other = fixtures.product(true);

        MvcTestResult result = create(ProjectFixtures.newTag("PO-"), """
                [{"productId":"%s","quantity":5},{"productId":"%s","quantity":2,"route":"DIRECT","note":"현장"}]
                """.formatted(product, other));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo("DRAFT");
        assertThat(result).bodyJson().extractingPath("$.data.project.id").isEqualTo(project.toString());
        assertThat(result).bodyJson().extractingPath("$.data.partner.id").isEqualTo(partner.toString());
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[*].lineNo")
                .asArray()
                .containsExactly(1, 2);
        assertThat(result).bodyJson().extractingPath("$.data.lines[0].route").isEqualTo("WAREHOUSE");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].remainingQuantity")
                .isEqualTo(5);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[1].product.id")
                .isEqualTo(other.toString());
        assertThat(result).bodyJson().doesNotHavePath("$.data.deletedAt");
    }

    @Test
    void 진행_중이_아닌_프로젝트_사용_중지된_거래처는_400() {
        UUID done = fixtures.project("COMPLETED");
        String lines = "[]";

        MvcTestResult closed = fixtures.post(manager, BASE, body(done, partner, null, lines));
        MvcTestResult missing = fixtures.post(manager, BASE, body(UUID.randomUUID(), partner, null, lines));
        MvcTestResult inactive = fixtures.post(manager, BASE, body(project, fixtures.partner(false), null, lines));

        assertThat(closed).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("PROJECT_CLOSED");
        assertThat(missing).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("projectId");
        assertThat(inactive).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("INACTIVE");
    }

    @Test
    void INV70_사용_중지된_제품은_고를_수_없다() {
        UUID inactive = fixtures.product(false);

        MvcTestResult result = create(null, "[{\"productId\":\"" + inactive + "\",\"quantity\":1}]");
        MvcTestResult missing = create(null, "[{\"productId\":\"" + UUID.randomUUID() + "\",\"quantity\":1}]");

        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("PRODUCT_INACTIVE");
        assertThat(result).bodyJson().extractingPath("$.data.details.productId").isEqualTo(inactive.toString());
        assertThat(missing).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("lines[0].productId");
    }

    @Test
    void INV31_같은_거래처의_문서번호는_삭제된_문서와도_겹칠_수_없다() {
        String no = ProjectFixtures.newTag("PO-");
        String deletedNo = ProjectFixtures.newTag("PO-");
        UUID existing = fixtures.document(project, partner, "CONFIRMED", no);
        UUID gone = fixtures.document(project, partner, "DRAFT", deletedNo);
        fixtures.set("trade_documents", gone, "deleted_at = now(), deleted_by = uuidv7()");

        MvcTestResult duplicate = create(no, "[]");
        MvcTestResult deleted = create(deletedNo, "[]");
        MvcTestResult otherPartner = fixtures.post(manager, BASE, body(project, fixtures.partner(true), no, "[]"));

        assertThat(duplicate).bodyJson().extractingPath("$.code").isEqualTo("DOCUMENT_NO_DUPLICATE");
        assertThat(duplicate).bodyJson().extractingPath("$.data.details.id").isEqualTo(existing.toString());
        assertThat(duplicate)
                .bodyJson()
                .extractingPath("$.data.details.deleted")
                .isEqualTo(false);
        assertThat(deleted).bodyJson().extractingPath("$.data.details.deleted").isEqualTo(true);
        assertThat(otherPartner).hasStatus(HttpStatus.CREATED);
    }

    @Test
    void DOCUMENT_MANAGE가_없으면_쓰기는_403_조회는_된다() {
        Cookie viewer = logins.loginWithPermissions("STOCK_OPERATE");
        UUID id = fixtures.document(project, partner, "DRAFT", null);

        assertThat(fixtures.post(viewer, BASE, body(project, partner, null, "[]")))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.patch(viewer, BASE + "/{id}", "{\"version\":0}", id))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.delete(viewer, BASE + "/{id}", 0, id)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(confirm(viewer, id, 0)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.get(viewer, BASE + "/{id}", id)).hasStatus(HttpStatus.OK);
    }

    @Test
    void 작성_중_문서는_머리와_품목을_모두_고친다_뺀_줄_번호는_다시_쓰지_않는다() {
        UUID id = fixtures.document(project, partner, "DRAFT", null);
        UUID first = fixtures.line(id, 1, product, 3);
        fixtures.line(id, 2, product, 4);
        UUID other = fixtures.product(true);

        MvcTestResult result = fixtures.patch(
                manager, BASE + "/{id}", """
                {"version":0,"documentNo":"%s","documentDate":"2026-11-20","note":"메모",
                 "lines":[{"id":"%s","productId":"%s","quantity":7},{"productId":"%s","quantity":1}]}
                """.formatted(ProjectFixtures.newTag("PO-"), first, other, product), id);

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data.documentDate").isEqualTo("2026-11-20");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[*].lineNo")
                .asArray()
                .containsExactly(1, 3);
        assertThat(result).bodyJson().extractingPath("$.data.lines[0].quantity").isEqualTo(7);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].product.id")
                .isEqualTo(other.toString());
        assertThat(result).bodyJson().extractingPath("$.data.version").isEqualTo(1);
        assertThat(changeCount(id)).isZero();
        assertThat(fixtures.patch(manager, BASE + "/{id}", "{\"version\":0,\"note\":\"늦음\"}", id))
                .hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void 다른_문서의_줄_id는_400() {
        UUID id = fixtures.document(project, partner, "DRAFT", null);
        UUID foreign = fixtures.line(fixtures.document(project, partner, "DRAFT", null), 1, product, 1);

        MvcTestResult result = fixtures.patch(manager, BASE + "/{id}", """
                {"version":0,"lines":[{"id":"%s","productId":"%s","quantity":1}]}
                """.formatted(foreign, product), id);

        assertThat(result).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("lines[0].id");
    }

    @Test
    void 확정_문서는_메모만_고치고_이력에_남는다_다른_항목은_400() {
        UUID id = fixtures.document(project, partner, "CONFIRMED", null);
        UUID line = fixtures.line(id, 1, product, 3);

        MvcTestResult note = fixtures.patch(manager, BASE + "/{id}", "{\"version\":0,\"note\":\"확정 뒤 메모\"}", id);
        MvcTestResult quantity = fixtures.patch(manager, BASE + "/{id}", """
                {"version":1,"lines":[{"id":"%s","productId":"%s","quantity":9}]}
                """.formatted(line, product), id);
        MvcTestResult date =
                fixtures.patch(manager, BASE + "/{id}", "{\"version\":1,\"documentDate\":\"2026-01-01\"}", id);
        MvcTestResult same = fixtures.patch(manager, BASE + "/{id}", """
                {"version":1,"documentDate":"2026-11-01","lines":[{"id":"%s","productId":"%s","quantity":3}]}
                """.formatted(line, product), id);

        assertThat(note).hasStatus(HttpStatus.OK);
        assertThat(changeCount(id)).isEqualTo(1);
        assertThat(quantity).bodyJson().extractingPath("$.code").isEqualTo("TRADE_DOCUMENT_STATE_INVALID");
        assertThat(date).bodyJson().extractingPath("$.code").isEqualTo("TRADE_DOCUMENT_STATE_INVALID");
        assertThat(same).hasStatus(HttpStatus.OK);
    }

    @Test
    void 완료_문서는_메모만_취소_문서는_아무것도_못_고친다() {
        UUID completed = fixtures.document(project, partner, "COMPLETED", null);
        UUID cancelled = fixtures.document(project, partner, "CANCELLED", null);

        assertThat(fixtures.patch(manager, BASE + "/{id}", "{\"version\":0,\"note\":\"끝\"}", completed))
                .hasStatus(HttpStatus.OK);
        assertThat(fixtures.patch(manager, BASE + "/{id}", "{\"version\":1,\"documentNo\":\"X\"}", completed))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("TRADE_DOCUMENT_STATE_INVALID");
        assertThat(fixtures.patch(manager, BASE + "/{id}", "{\"version\":0,\"note\":\"x\"}", cancelled))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("TRADE_DOCUMENT_STATE_INVALID");
    }

    @Test
    void INV55_기준일_이전_처리_수량은_STOCK_ADJUST만_바꾸고_이력에_남긴다() {
        Cookie adjuster = logins.loginWithPermissions("DOCUMENT_MANAGE", "STOCK_ADJUST");
        UUID id = fixtures.document(project, partner, "CONFIRMED", null);
        UUID line = fixtures.line(id, 1, product, 5);
        String body = """
                {"version":0,"lines":[{"id":"%s","productId":"%s","quantity":5,"openingFulfilledQuantity":%d}]}
                """;

        MvcTestResult forbidden = fixtures.patch(manager, BASE + "/{id}", body.formatted(line, product, 2), id);
        MvcTestResult tooMany = fixtures.patch(adjuster, BASE + "/{id}", body.formatted(line, product, 6), id);
        MvcTestResult result = fixtures.patch(adjuster, BASE + "/{id}", body.formatted(line, product, 2), id);

        assertThat(forbidden).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(tooMany).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("EXCEEDS_QUANTITY");
        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].openingFulfilledQuantity")
                .isEqualTo(2);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[0].remainingQuantity")
                .isEqualTo(3);
        assertThat(jdbc.sql("""
                        SELECT old_value || '>' || new_value FROM project.trade_document_changes
                        WHERE document_id = :id AND line_id = :line AND field_name = 'openingFulfilledQuantity'
                        """)
                        .param("id", id)
                        .param("line", line)
                        .query(String.class)
                        .single())
                .isEqualTo("0>2");
    }

    @Test
    void INV55_마감된_달이_있으면_기준일_이전_처리_수량을_바꿀_수_없다() {
        Cookie adjuster = logins.loginWithPermissions("DOCUMENT_MANAGE", "STOCK_ADJUST");
        UUID id = fixtures.document(project, partner, "DRAFT", null);
        UUID line = fixtures.line(id, 1, product, 5);
        UUID closing = jdbc.sql("""
                        INSERT INTO inventory.period_closings (period, status, closed_at) VALUES ('2000-02', 'CLOSED', now())
                        RETURNING id
                        """).query(UUID.class).single();
        try {
            MvcTestResult result = fixtures.patch(adjuster, BASE + "/{id}", """
                    {"version":0,"lines":[{"id":"%s","productId":"%s","quantity":5,"openingFulfilledQuantity":1}]}
                    """.formatted(line, product), id);

            assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("PERIOD_CLOSED");
            assertThat(result).bodyJson().extractingPath("$.data.invariant").isEqualTo("INV-55");
        } finally {
            jdbc.sql("DELETE FROM inventory.period_closings WHERE id = :id")
                    .param("id", closing)
                    .update();
        }
    }

    @Test
    void 기준일_이전_처리나_변경_이력이_있는_줄은_뺄_수_없다() {
        UUID id = fixtures.document(project, partner, "DRAFT", null);
        UUID processed = fixtures.line(id, 1, product, 5);
        UUID kept = fixtures.line(id, 2, product, 5);
        fixtures.set("trade_lines", processed, "opening_fulfilled_quantity = 1");

        MvcTestResult result = fixtures.patch(manager, BASE + "/{id}", """
                {"version":0,"lines":[{"id":"%s","productId":"%s","quantity":5}]}
                """.formatted(kept, product), id);

        assertThat(result).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("LINE_HAS_HISTORY");
    }

    @Test
    void 작성_중은_확정하고_빈_문서나_확정된_문서는_400() {
        UUID id = fixtures.document(project, partner, "DRAFT", null);
        UUID empty = fixtures.document(project, partner, "DRAFT", null);
        fixtures.line(id, 1, product, 1);

        UUID key = UUID.randomUUID();
        MvcTestResult confirmed = confirm(manager, id, 0, key);
        MvcTestResult replay = confirm(manager, id, 0, key);
        MvcTestResult again = confirm(manager, id, 1, UUID.randomUUID());
        MvcTestResult noLines = confirm(manager, empty, 0, UUID.randomUUID());

        assertThat(confirmed).hasStatus(HttpStatus.OK);
        assertThat(confirmed).bodyJson().extractingPath("$.data.status").isEqualTo("CONFIRMED");
        assertThat(replay).hasStatus(HttpStatus.OK);
        assertThat(again).bodyJson().extractingPath("$.code").isEqualTo("TRADE_DOCUMENT_STATE_INVALID");
        assertThat(noLines).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("EMPTY");
    }

    @Test
    void 처리가_없는_작성_중_확정_문서만_지우고_삭제된_문서도_상세로_본다() {
        UUID draft = fixtures.document(project, partner, "CONFIRMED", null);
        UUID processed = fixtures.document(project, partner, "CONFIRMED", null);
        fixtures.set("trade_lines", fixtures.line(processed, 1, product, 3), "fulfilled_quantity = 1");
        UUID completed = fixtures.document(project, partner, "COMPLETED", null);

        assertThat(fixtures.delete(manager, BASE + "/{id}", 0, draft)).hasStatus(HttpStatus.OK);
        MvcTestResult detail = fixtures.get(manager, BASE + "/{id}", draft);
        assertThat(detail).bodyJson().extractingPath("$.data.deletedAt").isNotNull();
        assertThat(detail).bodyJson().extractingPath("$.data.deletedBy.id").isNotNull();
        assertThat(fixtures.get(manager, BASE + "?projectId=" + project))
                .bodyJson()
                .extractingPath("$.data.items[*].id")
                .asArray()
                .doesNotContain(draft.toString());
        assertThat(fixtures.delete(manager, BASE + "/{id}", 0, processed))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("TRADE_DOCUMENT_STATE_INVALID");
        assertThat(fixtures.delete(manager, BASE + "/{id}", 0, completed))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("TRADE_DOCUMENT_STATE_INVALID");
    }

    @Test
    void 목록은_프로젝트_상태_문서번호_제품_잔량_조건으로_찾는다() {
        String tag = ProjectFixtures.newTag("L");
        UUID open = fixtures.document(project, partner, "CONFIRMED", tag + "-1");
        UUID full = fixtures.document(project, partner, "DRAFT", tag + "-2");
        fixtures.line(open, 1, product, 3);
        fixtures.set("trade_lines", fixtures.line(full, 1, fixtures.product(true), 2), "closed_quantity = 2");
        String base = BASE + "?projectId=" + project;

        assertThat(ids(fixtures.get(manager, base + "&documentNo=" + tag.toLowerCase())))
                .containsExactlyInAnyOrder(open, full);
        assertThat(ids(fixtures.get(manager, base + "&status=CONFIRMED"))).containsExactly(open);
        assertThat(ids(fixtures.get(manager, base + "&productId=" + product))).containsExactly(open);
        assertThat(ids(fixtures.get(manager, base + "&hasRemaining=true"))).containsExactly(open);
        assertThat(ids(fixtures.get(manager, base + "&hasRemaining=false"))).containsExactly(full);
        assertThat(fixtures.get(manager, base)).bodyJson().doesNotHavePath("$.data.items[0].lines");
        assertThat(fixtures.get(manager, base + "&sort=partner")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void 삭제되지_않은_문서의_품목은_제품_이력이고_작성_중_확정_문서의_품목은_사용_중지를_막는다() {
        UUID done = fixtures.product(true);
        UUID gone = fixtures.product(true);
        fixtures.line(fixtures.document(project, partner, "DRAFT", null), 1, product, 1);
        fixtures.line(fixtures.document(project, partner, "COMPLETED", null), 1, done, 1);
        UUID deleted = fixtures.document(project, partner, "DRAFT", null);
        fixtures.line(deleted, 1, gone, 1);
        fixtures.set("trade_documents", deleted, "deleted_at = now(), deleted_by = uuidv7()");

        Set<UUID> history = productUsages.stream()
                .flatMap(usage -> usage.withHistory(List.of(product, done, gone)).stream())
                .collect(Collectors.toSet());
        long open = productUsages.stream()
                .mapToLong(usage -> usage.openUsage(done).openDocumentLines())
                .sum();
        long openDraft = productUsages.stream()
                .mapToLong(usage -> usage.openUsage(product).openDocumentLines())
                .sum();

        assertThat(history).containsExactlyInAnyOrder(product, done);
        assertThat(open).isZero();
        assertThat(openDraft).isEqualTo(1);
    }

    private MvcTestResult create(String documentNo, String lines) {
        return fixtures.post(manager, BASE, body(project, partner, documentNo, lines));
    }

    private static String body(UUID projectId, UUID partnerId, String documentNo, String lines) {
        return """
                {"projectId":"%s","tradeType":"PURCHASE","partnerId":"%s",%s"documentDate":"2026-11-02","lines":%s}
                """.formatted(
                projectId, partnerId, documentNo == null ? "" : "\"documentNo\":\"" + documentNo + "\",", lines);
    }

    private MvcTestResult confirm(Cookie session, UUID id, int version) {
        return confirm(session, id, version, UUID.randomUUID());
    }

    private MvcTestResult confirm(Cookie session, UUID id, int version, UUID key) {
        return fixtures.postWithKey(session, BASE + "/{id}/confirm", key, "{\"version\":" + version + "}", id);
    }

    private long changeCount(UUID documentId) {
        return jdbc.sql("SELECT count(*) FROM project.trade_document_changes WHERE document_id = :id")
                .param("id", documentId)
                .query(Long.class)
                .single();
    }

    private static List<UUID> ids(MvcTestResult result) {
        try {
            List<String> values = JsonPath.read(
                    result.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.data.items[*].id");
            return values.stream().map(UUID::fromString).toList();
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
