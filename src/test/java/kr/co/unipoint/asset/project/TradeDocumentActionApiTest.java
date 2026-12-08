package kr.co.unipoint.asset.project;

import static kr.co.unipoint.asset.support.StockFixtures.read;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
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

/**
 * 거래 문서 취소·품목 잔량 마감·매입을 매출로 복사·복구와 삭제된 문서 목록 (API 목록 "거래 문서 취소" 등, INV-28·54·66·70, #88). 배정은 예정 배정
 * API로 만든다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TradeDocumentActionApiTest {

    private static final String BASE = "/api/v1/project/trade-document";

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
        manager = logins.loginWithPermissions("DOCUMENT_MANAGE", "CLOSING");
        project = fixtures.project("ACTIVE");
        partner = fixtures.partner(true);
        product = fixtures.product(true);
    }

    @Test
    void 권한이_없으면_취소_복사_복구는_DOCUMENT_MANAGE_잔량_마감은_CLOSING이_없어_403() {
        Cookie closer = logins.loginWithPermissions("CLOSING");
        Cookie documentOnly = logins.loginWithPermissions("DOCUMENT_MANAGE");
        UUID id = fixtures.document(project, partner, "CONFIRMED", null);
        UUID line = fixtures.line(id, 1, product, 3);

        assertThat(cancel(closer, id, 0)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.post(closer, BASE + "/{id}/copy-to-sales", "{\"partnerId\":\"" + partner + "\"}", id))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.post(closer, BASE + "/{id}/restore", "{\"version\":0}", id))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(close(documentOnly, id, line, 0)).hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void 확정_문서를_사유와_함께_취소하고_작성_중_문서는_400() {
        UUID id = fixtures.document(project, partner, "CONFIRMED", null);
        fixtures.line(id, 1, product, 3);
        UUID draft = fixtures.document(project, partner, "DRAFT", null);

        MvcTestResult result = cancel(manager, id, 0);

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo("CANCELLED");
        assertThat(jdbc.sql("""
                        SELECT field_name || ':' || old_value || '>' || new_value || ':' || reason
                        FROM project.trade_document_changes WHERE document_id = :id
                        """).param("id", id).query(String.class).list())
                .containsExactly("status:CONFIRMED>CANCELLED:단가 협의 결렬");
        assertThat(cancel(manager, draft, 0))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("TRADE_DOCUMENT_STATE_INVALID");
    }

    @Test
    void 처리나_배정이_있는_문서는_취소할_수_없다() {
        UUID processed = fixtures.document(project, partner, "CONFIRMED", null);
        fakeFulfilled(fixtures.line(processed, 1, product, 3), 1);
        UUID allocated = fixtures.document(project, partner, "CONFIRMED", null);
        plan(fixtures.line(allocated, 1, product, 3), 1);

        assertThat(cancel(manager, processed, 0))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("TRADE_DOCUMENT_HAS_PROCESSING");
        assertThat(cancel(manager, allocated, 0))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("TRADE_DOCUMENT_HAS_PROCESSING");
    }

    @Test
    void 같은_키로_다시_취소하면_같은_응답이다() {
        UUID id = fixtures.document(project, partner, "CONFIRMED", null);
        fixtures.line(id, 1, product, 3);
        UUID key = UUID.randomUUID();
        String body = "{\"reason\":\"중복\",\"version\":0}";

        MvcTestResult first = fixtures.postWithKey(manager, BASE + "/{id}/cancel", key, body, id);
        MvcTestResult second = fixtures.postWithKey(manager, BASE + "/{id}/cancel", key, body, id);

        assertThat(first).hasStatus(HttpStatus.OK);
        assertThat(second).hasStatus(HttpStatus.OK);
        assertThat(second).bodyJson().extractingPath("$.data.status").isEqualTo("CANCELLED");
    }

    @Test
    void INV28_잔량을_마감하면_사유가_남고_모든_품목이_끝나면_완료되며_배정을_푼다() {
        UUID id = fixtures.document(project, partner, "CONFIRMED", null);
        UUID first = fixtures.line(id, 1, product, 5);
        UUID second = fixtures.line(id, 2, fixtures.product(true), 2);
        UUID planned = plan(first, 2);

        MvcTestResult closed = close(manager, id, first, 0);
        int version = fixtures.version("trade_documents", id);
        MvcTestResult done = close(manager, id, second, version);
        MvcTestResult again = close(manager, id, first, version + 1);

        assertThat(closed).hasStatus(HttpStatus.OK);
        assertThat(closed).bodyJson().extractingPath("$.data.status").isEqualTo("CONFIRMED");
        assertThat(closed)
                .bodyJson()
                .extractingPath("$.data.lines[0].closedQuantity")
                .isEqualTo(5);
        assertThat(closed)
                .bodyJson()
                .extractingPath("$.data.lines[0].remainingQuantity")
                .isEqualTo(0);
        assertThat(closed)
                .bodyJson()
                .extractingPath("$.data.lines[0].closedReason")
                .isEqualTo("단가 협의 결렬");
        assertThat(closed).bodyJson().doesNotHavePath("$.data.lines[1].closedReason");
        assertThat(done).bodyJson().extractingPath("$.data.status").isEqualTo("COMPLETED");
        assertThat(closed)
                .bodyJson()
                .extractingPath("$.data.releasedAllocations[*].id")
                .asArray()
                .containsExactly(planned.toString());
        assertThat(closed)
                .bodyJson()
                .extractingPath("$.data.releasedAllocations[0].quantity")
                .isEqualTo(2);
        assertThat(closed)
                .bodyJson()
                .extractingPath("$.data.releasedAllocations[0].product.id")
                .isEqualTo(product.toString());
        assertThat(done)
                .bodyJson()
                .extractingPath("$.data.releasedAllocations")
                .asArray()
                .isEmpty();
        assertThat(jdbc.sql("SELECT status FROM allocation.allocations WHERE id = :id")
                        .param("id", planned)
                        .query(String.class)
                        .single())
                .isEqualTo("RELEASED");
        assertThat(jdbc.sql("""
                        SELECT count(*) FROM admin.notifications
                        WHERE notification_type = 'ALLOCATION_RELEASED' AND target_id = :id
                        """).param("id", planned).query(Long.class).single())
                .isEqualTo(1L);
        assertThat(again).bodyJson().extractingPath("$.code").isEqualTo("TRADE_DOCUMENT_STATE_INVALID");
        assertThat(jdbc.sql("""
                        SELECT field_name || ':' || old_value || '>' || new_value
                        FROM project.trade_document_changes WHERE line_id = :id
                        """).param("id", first).query(String.class).list()).containsExactly("closedQuantity:0>5");
    }

    @Test
    void 이미_마감했거나_잔량이_없거나_작성_중_문서의_품목은_마감할_수_없다() {
        UUID id = fixtures.document(project, partner, "CONFIRMED", null);
        UUID closed = fixtures.line(id, 1, product, 3);
        fixtures.set("trade_lines", closed, "closed_quantity = 3, closed_reason = 'x', closed_at = now()");
        fixtures.line(id, 2, fixtures.product(true), 3);
        UUID draft = fixtures.document(project, partner, "DRAFT", null);
        UUID draftLine = fixtures.line(draft, 1, product, 3);

        assertThat(close(manager, id, closed, 0))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("TRADE_LINE_CLOSED");
        assertThat(close(manager, id, UUID.randomUUID(), 0)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(close(manager, draft, draftLine, 0))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("TRADE_DOCUMENT_STATE_INVALID");
    }

    @Test
    void 매입을_매출로_복사하면_마감한_수량을_뺀_품목으로_작성_중_매출_문서가_생긴다() {
        UUID source = fixtures.document(project, partner, "CONFIRMED", ProjectFixtures.newTag("PO-"));
        fixtures.set("trade_lines", fixtures.line(source, 1, product, 5), "closed_quantity = 2, closed_at = now()");
        fixtures.set(
                "trade_lines",
                fixtures.line(source, 2, fixtures.product(true), 2),
                "closed_quantity = 2, closed_at = now()");
        UUID other = fixtures.product(true);
        fixtures.set("trade_lines", fixtures.line(source, 3, other, 4), "route = 'DIRECT'");
        UUID customer = fixtures.partner(true);

        MvcTestResult result = fixtures.post(
                manager,
                BASE + "/{id}/copy-to-sales",
                "{\"partnerId\":\"" + customer + "\",\"documentNo\":\"" + ProjectFixtures.newTag("SO-") + "\"}",
                source);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.tradeType").isEqualTo("SALES");
        assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo("DRAFT");
        assertThat(result).bodyJson().extractingPath("$.data.project.id").isEqualTo(project.toString());
        assertThat(result).bodyJson().extractingPath("$.data.partner.id").isEqualTo(customer.toString());
        assertThat(result).bodyJson().extractingPath("$.data.documentDate").isNotNull();
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.copiedFromDocument.id")
                .isEqualTo(source.toString());
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.copiedFromDocument.tradeType")
                .isEqualTo("PURCHASE");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[*].quantity")
                .asArray()
                .containsExactly(3, 4);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.lines[1].product.id")
                .isEqualTo(other.toString());
        assertThat(result).bodyJson().extractingPath("$.data.lines[1].route").isEqualTo("DIRECT");
    }

    @Test
    void 매출_취소_문서는_복사할_수_없고_사용_중지된_제품이_있으면_400() {
        UUID sales = fixtures.document(project, "SALES", partner, "CONFIRMED", null);
        fixtures.line(sales, 1, product, 1);
        UUID cancelled = fixtures.document(project, partner, "CANCELLED", null);
        fixtures.line(cancelled, 1, product, 1);
        UUID inactive = fixtures.document(project, partner, "CONFIRMED", null);
        fixtures.line(inactive, 1, fixtures.product(false), 1);
        String body = "{\"partnerId\":\"" + partner + "\"}";

        assertThat(fixtures.post(manager, BASE + "/{id}/copy-to-sales", body, sales))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("TRADE_DOCUMENT_STATE_INVALID");
        assertThat(fixtures.post(manager, BASE + "/{id}/copy-to-sales", body, cancelled))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("TRADE_DOCUMENT_STATE_INVALID");
        assertThat(fixtures.post(manager, BASE + "/{id}/copy-to-sales", body, inactive))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("PRODUCT_INACTIVE");
    }

    @Test
    void INV54_삭제된_문서를_목록에서_보고_복구해도_처리가_생기지_않는다() {
        UUID id = fixtures.document(project, partner, "CONFIRMED", null);
        fixtures.line(id, 1, product, 3);
        assertThat(fixtures.delete(manager, BASE + "/{id}", 0, id)).hasStatus(HttpStatus.OK);
        int version = fixtures.version("trade_documents", id);

        MvcTestResult deleted =
                fixtures.get(manager, BASE + "?projectId=" + project + "&deleted=true&sort=deletedAt,desc");
        MvcTestResult stale = fixtures.post(manager, BASE + "/{id}/restore", "{\"version\":" + (version + 5) + "}", id);
        MvcTestResult restored = fixtures.post(manager, BASE + "/{id}/restore", "{\"version\":" + version + "}", id);
        MvcTestResult again = fixtures.post(manager, BASE + "/{id}/restore", "{\"version\":" + (version + 1) + "}", id);

        assertThat(deleted)
                .bodyJson()
                .extractingPath("$.data.items[*].id")
                .asArray()
                .containsExactly(id.toString());
        assertThat(stale).hasStatus(HttpStatus.CONFLICT);
        assertThat(restored).hasStatus(HttpStatus.OK);
        assertThat(restored).bodyJson().doesNotHavePath("$.data.deletedAt");
        assertThat(restored).bodyJson().extractingPath("$.data.status").isEqualTo("CONFIRMED");
        assertThat(restored)
                .bodyJson()
                .extractingPath("$.data.lines[0].remainingQuantity")
                .isEqualTo(3);
        assertThat(restored)
                .bodyJson()
                .extractingPath("$.data.lines[0].fulfilledQuantity")
                .isEqualTo(0);
        assertThat(again).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(fixtures.get(manager, BASE + "?projectId=" + project + "&deleted=true"))
                .bodyJson()
                .extractingPath("$.data.items")
                .asArray()
                .isEmpty();
    }

    @Test
    void INV66_진행_중이_아닌_프로젝트의_문서는_복구할_수_없다() {
        UUID id = fixtures.document(project, partner, "DRAFT", null);
        fixtures.set("trade_documents", id, "deleted_at = now(), deleted_by = uuidv7()");
        fixtures.set("projects", project, "status = 'COMPLETED'");

        assertThat(fixtures.post(manager, BASE + "/{id}/restore", "{\"version\":0}", id))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("TRADE_DOCUMENT_STATE_INVALID");
    }

    private MvcTestResult cancel(Cookie session, UUID id, int version) {
        return fixtures.postWithKey(
                session,
                BASE + "/{id}/cancel",
                UUID.randomUUID(),
                "{\"reason\":\"단가 협의 결렬\",\"version\":" + version + "}",
                id);
    }

    private MvcTestResult close(Cookie session, UUID id, UUID lineId, int version) {
        return fixtures.postWithKey(
                session,
                BASE + "/{id}/line/{lineId}/close",
                UUID.randomUUID(),
                "{\"reason\":\"단가 협의 결렬\",\"version\":" + version + "}",
                id,
                lineId);
    }

    /** 이 품목을 출처로 문서와 같은 프로젝트에 예정 배정을 만든다. */
    private UUID plan(UUID line, int quantity) {
        Cookie operator = logins.loginWithPermissions("STOCK_OPERATE");
        MvcTestResult result = fixtures.postWithKey(
                operator,
                "/api/v1/allocation/planned",
                UUID.randomUUID(),
                "{\"projectId\":\"%s\",\"sourceTradeLineId\":\"%s\",\"quantity\":%d}"
                        .formatted(project, line, quantity));
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return UUID.fromString(read(result, "$.data.id"));
    }

    private void fakeFulfilled(UUID line, int quantity) {
        fixtures.set("trade_lines", line, "fulfilled_quantity = " + quantity);
        faked.add(line);
    }
}
