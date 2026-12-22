package kr.co.unipoint.asset.admin.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.admin.application.AdminRefs.UserRef;
import kr.co.unipoint.asset.admin.application.ChangeHistoryFilter;
import kr.co.unipoint.asset.admin.application.ChangeHistoryQueries;
import kr.co.unipoint.asset.admin.application.ChangeHistoryView;
import kr.co.unipoint.asset.admin.application.ChangeTargetType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 모듈마다 있는 변경 이력 테이블을 SQL 하나(UNION ALL)로 모아 읽는다. 대상마다 같은 열(대상·이름·품목 번호·항목·전·후·사유·바꾼 사람·시각)로 맞춘다. 대상 이름은 조건(검색어)에 쓰여
 * 갈래마다 JOIN으로 만들고, 제품·거래처·프로젝트 id인 값은 한 페이지만 이름으로 바꾼다. 대상 id 조건은 갈래마다 대상 id 인덱스를 쓴다.
 */
@Component
class JdbcChangeHistoryQueries implements ChangeHistoryQueries {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private static final String HISTORY = """
            SELECT c.id, 'TRADE_DOCUMENT' AS target_type, c.document_id AS target_id, d.document_no AS target_label,
                   l.line_no, c.field_name AS field, c.old_value, c.new_value, c.reason, c.changed_by, c.changed_at,
                   d.project_id
            FROM project.trade_document_changes c
            JOIN project.trade_documents d ON d.id = c.document_id
            LEFT JOIN project.trade_lines l ON l.id = c.line_id
            UNION ALL
            SELECT c.id, 'LOAN', c.loan_id, ld.loan_no, l.line_no, c.field_name, c.old_value, c.new_value, c.reason,
                   c.changed_by, c.changed_at, ld.project_id
            FROM loan.loan_document_changes c
            JOIN loan.loan_documents ld ON ld.id = c.loan_id
            LEFT JOIN loan.loan_lines l ON l.id = c.line_id
            UNION ALL
            SELECT c.id, 'PRODUCT', c.product_id, p.item_code || ' ' || p.product_name, NULL, c.field_name, c.old_value,
                   c.new_value, c.reason, c.changed_by, c.changed_at, NULL
            FROM product.product_changes c
            JOIN product.products p ON p.id = c.product_id
            UNION ALL
            SELECT ev.id, 'EQUIPMENT', e.id,
                   p.item_code || ' ' || p.product_name || ' · 시리얼 ' || coalesce(e.serial_no, '미확인'), NULL,
                   ev.event_type, ev.old_value,
                   CASE WHEN ev.event_type = 'FIELD_REPAIR' THEN ev.note ELSE ev.new_value END,
                   CASE WHEN ev.event_type = 'FIELD_REPAIR' THEN NULL ELSE ev.note END, ev.created_by, ev.created_at, NULL
            FROM equipment.equipment_events ev
            JOIN equipment.equipment e ON e.id = ev.equipment_id
            JOIN product.products p ON p.id = e.product_id
            WHERE ev.event_type IN ('SERIAL_CORRECTED', 'SERIAL_CONFIRMED', 'NOTE_CHANGED', 'FIELD_REPAIR')
            UNION ALL
            SELECT c.id, 'WARRANTY', e.id,
                   p.item_code || ' ' || p.product_name || ' · 시리얼 ' || coalesce(e.serial_no, '미확인'), NULL, 'period',
                   CASE WHEN c.old_start_date IS NOT NULL OR c.old_end_date IS NOT NULL
                        THEN coalesce(c.old_start_date::text, '?') || ' ~ ' || coalesce(c.old_end_date::text, '?') END,
                   CASE WHEN c.new_start_date IS NOT NULL OR c.new_end_date IS NOT NULL
                        THEN coalesce(c.new_start_date::text, '?') || ' ~ ' || coalesce(c.new_end_date::text, '?') END,
                   c.reason, c.changed_by, c.changed_at, NULL
            FROM equipment.warranty_changes c
            JOIN equipment.warranties w ON w.id = c.warranty_id
            JOIN equipment.equipment e ON e.id = w.equipment_id
            JOIN product.products p ON p.id = e.product_id
            UNION ALL
            SELECT ev.id, 'ALLOCATION', a.id,
                   p.item_code || ' ' || p.product_name || ' → '
                       || coalesce(pr.project_code || ' ' || pr.project_name, ld.loan_no, '?')
                       || coalesce(' · 시리얼 ' || e.serial_no, ''), NULL,
                   ev.action, NULL, ev.quantity::text, ev.reason, ev.acted_by, ev.acted_at, a.project_id
            FROM allocation.allocation_events ev
            JOIN allocation.allocations a ON a.id = ev.allocation_id
            JOIN product.products p ON p.id = a.product_id
            LEFT JOIN project.projects pr ON pr.id = a.project_id
            LEFT JOIN loan.loan_documents ld ON ld.id = a.loan_document_id
            LEFT JOIN equipment.equipment e ON e.id = a.equipment_id
            WHERE ev.action IN ('ALLOCATE', 'CHANGE', 'RELEASE', 'MOVE_OUT', 'MOVE_IN')
            UNION ALL
            SELECT ev.id, 'PERIOD', NULL::uuid, ev.period::text, NULL, ev.action, NULL, NULL, ev.reason, ev.acted_by,
                   ev.acted_at, NULL
            FROM inventory.period_closing_events ev
            UNION ALL
            SELECT c.id, 'USER', c.user_id, u.name || ' (' || u.login_id || ')', NULL, c.field_name, c.old_value,
                   c.new_value, NULL, c.changed_by, c.changed_at, NULL
            FROM auth.user_changes c
            JOIN auth.users u ON u.id = c.user_id
            UNION ALL
            SELECT c.id, 'ROLE', c.role_id, r.name, NULL, c.field_name, c.old_value, c.new_value, NULL, c.changed_by,
                   c.changed_at, NULL
            FROM auth.role_changes c
            JOIN auth.roles r ON r.id = c.role_id
            """;

    /** 거래 문서·대차 변경에서 다른 기록을 가리키는 항목. 값은 id라 이름으로 바꾼다. */
    private static final String NAMED = """
            CASE WHEN h.target_type IN ('TRADE_DOCUMENT', 'LOAN') THEN
                CASE h.field
                    WHEN 'productId' THEN (SELECT x.item_code || ' ' || x.product_name FROM product.products x
                                           WHERE x.id = h.%1$s::uuid)
                    WHEN 'partnerId' THEN (SELECT x.partner_name FROM partner.partners x WHERE x.id = h.%1$s::uuid)
                    WHEN 'projectId' THEN (SELECT x.project_code || ' ' || x.project_name FROM project.projects x
                                           WHERE x.id = h.%1$s::uuid)
                END
            WHEN h.target_type = 'USER' AND h.field = 'roleId' THEN
                (SELECT x.name FROM auth.roles x WHERE x.id = h.%1$s::uuid)
            END""";

    private final JdbcClient jdbc;

    JdbcChangeHistoryQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Page<ChangeHistoryView> findPage(ChangeHistoryFilter filter, Pageable pageable) {
        Map<String, Object> params = new HashMap<>();
        List<String> conditions = new ArrayList<>();
        if (filter.targetTypes() != null && !filter.targetTypes().isEmpty()) {
            conditions.add("h.target_type IN (:targetTypes)");
            params.put(
                    "targetTypes",
                    filter.targetTypes().stream().map(ChangeTargetType::name).toList());
        }
        if (filter.targetId() != null) {
            conditions.add("h.target_id = :targetId");
            params.put("targetId", filter.targetId());
        }
        if (filter.projectId() != null) {
            conditions.add("h.project_id = :projectId");
            params.put("projectId", filter.projectId());
        }
        if (filter.keyword() != null) {
            conditions.add("h.target_label ILIKE :keyword ESCAPE '\\'");
            params.put("keyword", "%" + escapeLike(filter.keyword()) + "%");
        }
        if (filter.changedBy() != null) {
            conditions.add("h.changed_by = :changedBy");
            params.put("changedBy", filter.changedBy());
        }
        if (filter.changedFrom() != null) {
            conditions.add("h.changed_at >= :changedFrom");
            params.put("changedFrom", filter.changedFrom().atStartOfDay(SEOUL).toOffsetDateTime());
        }
        if (filter.changedTo() != null) {
            conditions.add("h.changed_at < :changedTo");
            params.put(
                    "changedTo",
                    filter.changedTo().plusDays(1).atStartOfDay(SEOUL).toOffsetDateTime());
        }
        String where = conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);
        String history = "(" + HISTORY + ") h" + where;
        long total = jdbc.sql("SELECT count(*) FROM " + history)
                .params(params)
                .query(Long.class)
                .single();
        if (total == 0) {
            return new PageImpl<>(List.of(), pageable, total);
        }
        List<ChangeHistoryView> items = jdbc.sql("WITH page AS (SELECT h.* FROM " + history
                        + " ORDER BY h.changed_at DESC, h.id DESC LIMIT :limit OFFSET :offset)\n"
                        + "SELECT h.*, u.name AS changed_by_name, " + NAMED.formatted("old_value")
                        + " AS old_name, " + NAMED.formatted("new_value") + " AS new_name\n"
                        + "FROM page h LEFT JOIN auth.users u ON u.id = h.changed_by\n"
                        + "ORDER BY h.changed_at DESC, h.id DESC")
                .params(params)
                .param("limit", pageable.getPageSize())
                .param("offset", pageable.getOffset())
                .query(JdbcChangeHistoryQueries::history)
                .list();
        return new PageImpl<>(items, pageable, total);
    }

    private static ChangeHistoryView history(ResultSet rs, int rowNum) throws SQLException {
        String oldName = rs.getString("old_name");
        String newName = rs.getString("new_name");
        return new ChangeHistoryView(
                rs.getObject("id", UUID.class),
                rs.getString("target_type"),
                rs.getObject("target_id", UUID.class),
                rs.getString("target_label"),
                rs.getObject("line_no", Integer.class),
                rs.getString("field"),
                oldName != null ? oldName : rs.getString("old_value"),
                newName != null ? newName : rs.getString("new_value"),
                rs.getString("reason"),
                new UserRef(rs.getObject("changed_by", UUID.class), rs.getString("changed_by_name")),
                rs.getObject("changed_at", OffsetDateTime.class)
                        .atZoneSameInstant(SEOUL)
                        .toOffsetDateTime());
    }

    /** {@code ILIKE}에서 {@code %}·{@code _}·{@code \}를 글자 그대로 찾게 한다. */
    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
