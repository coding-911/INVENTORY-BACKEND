package kr.co.unipoint.asset.project;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.product.api.ProductUsage;
import kr.co.unipoint.asset.support.StockFixtures;
import kr.co.unipoint.asset.support.TestLogins;
import kr.co.unipoint.asset.support.TestcontainersConfiguration;
import org.junit.jupiter.api.AfterEach;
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

    /** 원장 없이 처리 수량만 넣은 품목. 정합성 점검(C9)에 걸리므로 테스트가 끝나면 되돌린다 */
    final List<UUID> faked = new ArrayList<>();

    @AfterEach
    void resetFaked() {
        if (!faked.isEmpty()) {
            jdbc.sql("UPDATE project.trade_lines SET fulfilled_quantity = 0 WHERE id IN (:ids)")
                    .param("ids", faked)
                    .update();
        }
    }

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
    void 확정_문서는_수량_늘리기_품목_추가_날짜를_고치고_모두_이력에_남는다() {
        UUID id = fixtures.document(project, partner, "CONFIRMED", null);
        UUID line = fixtures.line(id, 1, product, 10);
        UUID battery = fixtures.product(true);

        MvcTestResult result = fixtures.patch(manager, BASE + "/{id}", """
                {"version":0,"documentDate":"2026-11-05","note":"고객 추가 요청",
                 "lines":[{"id":"%s","productId":"%s","quantity":12},{"productId":"%s","quantity":5}]}
                """.formatted(line, product, battery), id);

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo("CONFIRMED");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[*].quantity")
                .asArray()
                .containsExactly(12, 5);
        assertThat(changeFields(id)).containsExactlyInAnyOrder("documentDate", "note", "quantity", "lineAdded");
        // 더한 품목의 이력은 그 줄을 가리킨다(merge로 저장된 줄의 id).
        assertThat(jdbc.sql("""
                        SELECT l.line_no FROM project.trade_document_changes c
                        JOIN project.trade_lines l ON l.id = c.line_id
                        WHERE c.document_id = :id AND c.field_name = 'lineAdded'
                        """).param("id", id).query(Integer.class).single()).isEqualTo(2);
        assertThat(jdbc.sql("""
                        SELECT old_value || '>' || new_value FROM project.trade_document_changes
                        WHERE document_id = :id AND field_name = 'quantity'
                        """).param("id", id).query(String.class).single()).isEqualTo("10>12");
    }

    @Test
    void 처리된_수량보다_적게_줄이거나_처리된_품목의_제품을_바꾸면_400() {
        UUID id = fixtures.document(project, partner, "CONFIRMED", null);
        UUID line = fixtures.line(id, 1, product, 10);
        fakeFulfilled(line, 4);
        String body = """
                {"version":0,"lines":[{"id":"%s","productId":"%s","quantity":%d}]}
                """;

        MvcTestResult reduce = fixtures.patch(manager, BASE + "/{id}", body.formatted(line, product, 3), id);
        MvcTestResult product20 =
                fixtures.patch(manager, BASE + "/{id}", body.formatted(line, fixtures.product(true), 10), id);
        MvcTestResult ok = fixtures.patch(manager, BASE + "/{id}", body.formatted(line, product, 4), id);

        assertThat(reduce).bodyJson().extractingPath("$.code").isEqualTo("TRADE_LINE_REDUCE_BLOCKED");
        assertThat(reduce)
                .bodyJson()
                .extractingPath("$.data.details.processedQuantity")
                .isEqualTo(4);
        assertThat(product20).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("HAS_PROCESSING");
        assertThat(ok).hasStatus(HttpStatus.OK);
        assertThat(ok)
                .bodyJson()
                .extractingPath("$.data.lines[0].remainingQuantity")
                .isEqualTo(0);
    }

    @Test
    void 확정_문서의_거래처_프로젝트는_RECORD_CORRECT가_있고_처리가_없을_때만_바꾼다() {
        Cookie corrector = logins.loginWithPermissions("DOCUMENT_MANAGE", "RECORD_CORRECT");
        UUID id = fixtures.document(project, partner, "CONFIRMED", null);
        fixtures.line(id, 1, product, 3);
        UUID processed = fixtures.document(project, partner, "CONFIRMED", null);
        fakeFulfilled(fixtures.line(processed, 1, product, 3), 1);
        UUID other = fixtures.partner(true);
        String body = "{\"version\":0,\"partnerId\":\"" + other + "\"}";

        MvcTestResult forbidden = fixtures.patch(manager, BASE + "/{id}", body, id);
        MvcTestResult blocked = fixtures.patch(corrector, BASE + "/{id}", body, processed);
        MvcTestResult changed = fixtures.patch(corrector, BASE + "/{id}", body, id);

        assertThat(forbidden).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(blocked).bodyJson().extractingPath("$.code").isEqualTo("TRADE_DOCUMENT_HAS_PROCESSING");
        assertThat(changed).bodyJson().extractingPath("$.data.partner.id").isEqualTo(other.toString());
        assertThat(changeFields(id)).containsExactly("partnerId");
    }

    @Test
    void 작성_중_문서의_거래처는_RECORD_CORRECT_없이_바꾼다() {
        UUID id = fixtures.document(project, partner, "DRAFT", null);
        UUID other = fixtures.partner(true);

        MvcTestResult result =
                fixtures.patch(manager, BASE + "/{id}", "{\"version\":0,\"partnerId\":\"" + other + "\"}", id);

        assertThat(result).bodyJson().extractingPath("$.data.partner.id").isEqualTo(other.toString());
        assertThat(changeCount(id)).isZero();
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
    void 확정_뒤_고친_줄도_처리가_없으면_뺀다_뺀_줄은_표시만_하고_번호는_다시_쓰지_않는다() {
        UUID id = fixtures.document(project, partner, "CONFIRMED", null);
        UUID ups = fixtures.line(id, 1, product, 10);
        UUID battery = fixtures.line(id, 2, fixtures.product(true), 5);
        String keepBoth = """
                {"version":0,"lines":[{"id":"%s","productId":"%s","quantity":10},{"id":"%s","productId":"%s","quantity":3}]}
                """;
        UUID batteryProduct = jdbc.sql("SELECT product_id FROM project.trade_lines WHERE id = :id")
                .param("id", battery)
                .query(UUID.class)
                .single();

        assertThat(fixtures.patch(
                        manager, BASE + "/{id}", keepBoth.formatted(ups, product, battery, batteryProduct), id))
                .hasStatus(HttpStatus.OK);
        MvcTestResult removed = fixtures.patch(manager, BASE + "/{id}", """
                {"version":1,"lines":[{"id":"%s","productId":"%s","quantity":10},{"productId":"%s","quantity":1}]}
                """.formatted(ups, product, product), id);

        assertThat(removed).hasStatus(HttpStatus.OK);
        assertThat(removed)
                .bodyJson()
                .extractingPath("$.data.lines[*].lineNo")
                .asArray()
                .containsExactly(1, 3);
        assertThat(jdbc.sql("SELECT deleted_at IS NOT NULL FROM project.trade_lines WHERE id = :id")
                        .param("id", battery)
                        .query(Boolean.class)
                        .single())
                .isTrue();
        assertThat(changeFields(id)).contains("quantity", "lineRemoved", "lineAdded");
    }

    @Test
    void 처리된_수량이_있는_줄은_뺄_수_없다() {
        UUID id = fixtures.document(project, partner, "DRAFT", null);
        UUID processed = fixtures.line(id, 1, product, 5);
        UUID kept = fixtures.line(id, 2, product, 5);
        fixtures.set("trade_lines", processed, "opening_fulfilled_quantity = 1");

        MvcTestResult result = fixtures.patch(manager, BASE + "/{id}", """
                {"version":0,"lines":[{"id":"%s","productId":"%s","quantity":5}]}
                """.formatted(kept, product), id);

        assertThat(result).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("HAS_PROCESSING");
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
        fakeFulfilled(fixtures.line(processed, 1, product, 3), 1);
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
    void 목록은_입고_납품한_품목이_있는지로_찾고_기준일_이전_처리는_보지_않는다() {
        String tag = ProjectFixtures.newTag("F");
        UUID fresh = fixtures.document(project, partner, "CONFIRMED", tag + "-1");
        UUID opening = fixtures.document(project, partner, "CONFIRMED", tag + "-2");
        UUID done = fixtures.document(project, partner, "CONFIRMED", tag + "-3");
        fixtures.line(fresh, 1, product, 3);
        UUID openingLine = fixtures.line(opening, 1, product, 3);
        fixtures.line(done, 1, product, 3);
        UUID doneLine = fixtures.line(done, 2, product, 3);
        // 처리 수량을 SQL로 넣으면 원장과 어긋나 정합성 점검(마감 테스트)에 걸리므로 확인한 뒤 되돌린다.
        fixtures.set("trade_lines", openingLine, "opening_fulfilled_quantity = 1");
        fixtures.set("trade_lines", doneLine, "fulfilled_quantity = 1");
        String base = BASE + "?projectId=" + project + "&documentNo=" + tag;
        try {
            assertThat(ids(fixtures.get(manager, base + "&fulfilled=false"))).containsExactlyInAnyOrder(fresh, opening);
            assertThat(ids(fixtures.get(manager, base + "&fulfilled=true"))).containsExactly(done);
        } finally {
            fixtures.set("trade_lines", openingLine, "opening_fulfilled_quantity = 0");
            fixtures.set("trade_lines", doneLine, "fulfilled_quantity = 0");
        }
    }

    @Test
    void 잔량_조건은_경로와_제품을_함께_주면_그_품목만_본다() {
        String tag = ProjectFixtures.newTag("R");
        UUID other = fixtures.product(true);
        // direct: 창고 품목은 잔량 마감했고 직납 품목만 남음. warehouse: 이 제품은 잔량 마감했고 다른 제품만 남음.
        // 처리 수량을 SQL로 넣으면 원장과 어긋나 정합성 점검(마감 테스트)에 걸리므로 마감 수량으로 잔량을 없앤다.
        UUID direct = fixtures.document(project, partner, "CONFIRMED", tag + "-1");
        fixtures.set("trade_lines", fixtures.line(direct, 1, product, 2), "closed_quantity = 2");
        fixtures.set("trade_lines", fixtures.line(direct, 2, product, 3), "route = 'DIRECT'");
        UUID warehouse = fixtures.document(project, partner, "CONFIRMED", tag + "-2");
        fixtures.set("trade_lines", fixtures.line(warehouse, 1, product, 2), "closed_quantity = 2");
        fixtures.line(warehouse, 2, other, 1);
        String base = BASE + "?projectId=" + project + "&documentNo=" + tag;

        assertThat(ids(fixtures.get(manager, base + "&route=DIRECT"))).containsExactly(direct);
        assertThat(ids(fixtures.get(manager, base + "&route=WAREHOUSE"))).containsExactlyInAnyOrder(direct, warehouse);
        assertThat(ids(fixtures.get(manager, base + "&route=WAREHOUSE&hasRemaining=true")))
                .containsExactly(warehouse);
        assertThat(ids(fixtures.get(manager, base + "&route=DIRECT&hasRemaining=true")))
                .containsExactly(direct);
        assertThat(ids(fixtures.get(manager, base + "&route=WAREHOUSE&hasRemaining=false")))
                .containsExactly(direct);
        assertThat(ids(fixtures.get(manager, base + "&productId=" + product + "&hasRemaining=true")))
                .containsExactly(direct);
        assertThat(ids(fixtures.get(manager, base + "&productId=" + product + "&route=WAREHOUSE&hasRemaining=true")))
                .isEmpty();
        assertThat(fixtures.get(manager, base + "&route=TRUCK")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void 목록은_문서번호가_똑같은_것을_먼저_주고_품목의_처리_수량_합을_준다() {
        String tag = ProjectFixtures.newTag("E");
        UUID longer = fixtures.document(project, partner, "CONFIRMED", tag + "-1");
        UUID exact = fixtures.document(project, partner, "CONFIRMED", tag);
        fixtures.line(exact, 1, product, 3);
        fixtures.set("trade_lines", fixtures.line(exact, 2, fixtures.product(true), 2), "closed_quantity = 2");

        MvcTestResult list = fixtures.get(manager, BASE + "?documentNo=" + tag.toLowerCase() + "&sort=documentNo,desc");

        assertThat(ids(list)).containsExactly(exact, longer);
        assertThat(list)
                .bodyJson()
                .extractingPath("$.data.items[0].progress.quantity")
                .isEqualTo(5);
        assertThat(list)
                .bodyJson()
                .extractingPath("$.data.items[0].progress.fulfilledQuantity")
                .isEqualTo(0);
        assertThat(list)
                .bodyJson()
                .extractingPath("$.data.items[0].progress.closedQuantity")
                .isEqualTo(2);
        assertThat(list)
                .bodyJson()
                .extractingPath("$.data.items[1].progress.quantity")
                .isEqualTo(0);
    }

    @Test
    void 목록의_구분은_여러_개를_함께_찾는다() {
        String tag = ProjectFixtures.newTag("T");
        UUID purchase = fixtures.document(project, "PURCHASE", partner, "CONFIRMED", tag + "-PO");
        UUID preOrder = fixtures.document(project, "PRE_ORDER", partner, "CONFIRMED", tag + "-PRE");
        UUID sales = fixtures.document(project, "SALES", partner, "CONFIRMED", tag + "-SO");
        String base = BASE + "?projectId=" + project + "&documentNo=" + tag;

        assertThat(ids(fixtures.get(manager, base + "&tradeType=PURCHASE&tradeType=PRE_ORDER")))
                .containsExactlyInAnyOrder(purchase, preOrder);
        assertThat(ids(fixtures.get(manager, base + "&tradeType=SALES"))).containsExactly(sales);
        assertThat(ids(fixtures.get(manager, base))).containsExactlyInAnyOrder(purchase, preOrder, sales);
        assertThat(fixtures.get(manager, base + "&tradeType=RENTAL")).hasStatus(HttpStatus.BAD_REQUEST);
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

    @Test
    void 품목_내보내기는_목록_조건의_문서_품목을_한_줄씩_주고_수식은_막는다() {
        String documentNo = ProjectFixtures.newTag("EX-");
        UUID document = fixtures.document(project, partner, "CONFIRMED", documentNo);
        UUID other = fixtures.product(true);
        fixtures.line(document, 1, product, 5);
        UUID second = fixtures.line(document, 2, other, 2);
        fixtures.set("trade_lines", second, "note = '=HYPERLINK(1), 메모', route = 'DIRECT'");
        UUID draft = fixtures.document(project, partner, "DRAFT", ProjectFixtures.newTag("EX-"));
        fixtures.line(draft, 1, product, 1);
        String projectCode = value("SELECT project_code FROM project.projects WHERE id = :id", project);
        String partnerName = value("SELECT partner_name FROM partner.partners WHERE id = :id", partner);

        MvcTestResult result = fixtures.get(manager, BASE + "/line/export?projectId={p}&status=CONFIRMED", project);
        assertThat(StockFixtures.csvLines(result))
                .containsExactly(
                        "문서번호,문서일,구분,상태,프로젝트 코드,프로젝트명,거래처,줄 번호,Item Code,제품명,단위,수량,처리 수량,마감 수량,잔량,경로,품목 메모",
                        "%s,2026-11-01,발주서,확정,%s,시험 프로젝트,%s,1,%s,시험 제품,EA,5,0,0,5,창고 경유,"
                                .formatted(documentNo, projectCode, partnerName, itemCode(product)),
                        "%s,2026-11-01,발주서,확정,%s,시험 프로젝트,%s,2,%s,시험 제품,EA,2,0,0,2,현장 직납,\"'=HYPERLINK(1), 메모\""
                                .formatted(documentNo, projectCode, partnerName, itemCode(other)));
        assertThat(result.getResponse().getHeader("Content-Disposition"))
                .contains(URLEncoder.encode("거래문서_품목_", StandardCharsets.UTF_8));

        // 목록과 같은 조건이라 상태를 주지 않으면 작성 중 문서의 품목도 나온다
        assertThat(StockFixtures.csvLines(fixtures.get(manager, BASE + "/line/export?projectId={p}", project)))
                .hasSize(4);
        // 단가 빠진 문서 조건은 목록처럼 COST_VIEW가 있어야 한다
        assertThat(fixtures.get(manager, BASE + "/line/export?priceMissing=true"))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    private String value(String sql, UUID id) {
        return jdbc.sql(sql).param("id", id).query(String.class).single();
    }

    private String itemCode(UUID productId) {
        return value("SELECT item_code FROM product.products WHERE id = :id", productId);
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

    private List<String> changeFields(UUID documentId) {
        return jdbc.sql("SELECT field_name FROM project.trade_document_changes WHERE document_id = :id")
                .param("id", documentId)
                .query(String.class)
                .list();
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

    private void fakeFulfilled(UUID line, int quantity) {
        fixtures.set("trade_lines", line, "fulfilled_quantity = " + quantity);
        faked.add(line);
    }
}
