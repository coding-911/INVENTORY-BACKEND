package kr.co.unipoint.asset.cost.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.cost.application.CostChangeFilter;
import kr.co.unipoint.asset.cost.application.CostChangeQueries;
import kr.co.unipoint.asset.cost.application.CostChangeView;
import kr.co.unipoint.asset.cost.application.CostChangeView.Field;
import kr.co.unipoint.asset.cost.application.CostChangeView.Link;
import kr.co.unipoint.asset.cost.application.CostChangeView.UserRef;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * {@link CostChangeQueries}의 JdbcClient 구현. 대상 이름은 거래 품목·부대비용·대차 문서·원장 행을 읽어 만든다(조회 JOIN). 지운 부대비용도 이름이
 * 남는다(소프트 삭제).
 */
@Repository
class JdbcCostChangeQueries implements CostChangeQueries {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private static final Map<String, String> COST_TYPES =
            Map.of("SHIPPING", "운송", "INSTALL", "설치", "RENTAL", "대여료", "OTHER", "기타");

    /** 조건을 보는 데 쓰는 JOIN(문서·프로젝트 조건). 금액 변경 한 줄에 대상은 하나라 줄 수가 늘지 않는다. */
    private static final String FILTER_FROM = """
            FROM cost.cost_changes c
            LEFT JOIN project.trade_lines tl ON c.target_type = 'LINE_PRICE' AND tl.id = c.target_id
            LEFT JOIN project.trade_documents td ON td.id = tl.document_id
            LEFT JOIN cost.extra_costs ec ON c.target_type = 'EXTRA_COST' AND ec.id = c.target_id
            LEFT JOIN loan.loan_documents ld ON c.target_type = 'LOAN_FEE' AND ld.id = c.target_id
            WHERE TRUE
            """;

    /** 한 번에 한 대상을 바꾼 항목들이 한 건이다(같은 요청은 바꾼 시각이 같다). */
    private static final String GROUP = " GROUP BY c.target_type, c.target_id, c.changed_at, c.changed_by";

    private static final String SELECT = """
            SELECT g.*, u.name AS changed_by_name, tl.document_id, tl.line_no, td.document_no, tp.item_code,
                   tp.product_name, ec.project_id AS extra_project_id, ep.project_code, ec.cost_type, ec.cost_date,
                   ld.loan_no, le.transaction_id, st.transaction_no, le.item_code_snapshot, le.product_name_snapshot
            FROM g
            LEFT JOIN project.trade_lines tl ON g.target_type = 'LINE_PRICE' AND tl.id = g.target_id
            LEFT JOIN project.trade_documents td ON td.id = tl.document_id
            LEFT JOIN product.products tp ON tp.id = tl.product_id
            LEFT JOIN cost.extra_costs ec ON g.target_type = 'EXTRA_COST' AND ec.id = g.target_id
            LEFT JOIN project.projects ep ON ep.id = ec.project_id
            LEFT JOIN loan.loan_documents ld ON g.target_type = 'LOAN_FEE' AND ld.id = g.target_id
            LEFT JOIN inventory.ledger_entries le
              ON g.target_type IN ('OPENING_COST', 'UNPLANNED_RECEIPT_COST') AND le.id = g.target_id
            LEFT JOIN inventory.stock_transactions st ON st.id = le.transaction_id
            LEFT JOIN auth.users u ON u.id = g.changed_by
            ORDER BY g.changed_at DESC, g.id DESC
            """;

    private final JdbcClient jdbc;

    JdbcCostChangeQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Page<CostChangeView> findPage(CostChangeFilter filter, Pageable pageable) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        if (filter.targetType() != null) {
            conditions.add("c.target_type = :type");
            params.put("type", filter.targetType());
        }
        if (filter.targetId() != null) {
            conditions.add("c.target_id = :target");
            params.put("target", filter.targetId());
        }
        if (filter.tradeDocumentId() != null) {
            conditions.add("(tl.document_id = :document OR ec.trade_document_id = :document)");
            params.put("document", filter.tradeDocumentId());
        }
        if (filter.projectId() != null) {
            conditions.add("(td.project_id = :project OR ec.project_id = :project OR ld.project_id = :project)");
            params.put("project", filter.projectId());
        }
        if (filter.changedBy() != null) {
            conditions.add("c.changed_by = :changedBy");
            params.put("changedBy", filter.changedBy());
        }
        if (filter.changedFrom() != null) {
            conditions.add("c.changed_at >= :changedFrom");
            params.put("changedFrom", startOf(filter.changedFrom()));
        }
        if (filter.changedTo() != null) {
            conditions.add("c.changed_at < :changedTo");
            params.put("changedTo", startOf(filter.changedTo().plusDays(1)));
        }
        String where = FILTER_FROM + conditions.stream().map(c -> " AND " + c).reduce("", String::concat);
        long total = jdbc.sql("SELECT count(*) FROM (SELECT 1 " + where + GROUP + ") x")
                .params(params)
                .query(Long.class)
                .single();
        if (total == 0) {
            return new PageImpl<>(List.of(), pageable, 0);
        }
        List<Row> rows = jdbc.sql("""
                        WITH g AS (
                            SELECT (array_agg(c.id ORDER BY c.id))[1] AS id, c.target_type, c.target_id, c.changed_at,
                                   c.changed_by, max(c.reason) AS reason,
                                   array_agg(c.field_name ORDER BY c.id) AS field_names,
                                   array_agg(c.old_value ORDER BY c.id) AS old_values,
                                   array_agg(c.new_value ORDER BY c.id) AS new_values
                        """ + where + GROUP + """
                            ORDER BY c.changed_at DESC, 1 DESC
                            LIMIT :limit OFFSET :offset
                        )
                        """ + SELECT)
                .params(params)
                .param("limit", pageable.getPageSize())
                .param("offset", pageable.getOffset())
                .query(JdbcCostChangeQueries::row)
                .list();
        Map<UUID, List<CurrencyChange>> currencies = currencyChanges(
                rows.stream().map(r -> r.view().targetId()).distinct().toList());
        List<CostChangeView> items = rows.stream()
                .map(r -> r.view()
                        .withCurrencies(
                                currencyAt(
                                        currencies.get(r.view().targetId()),
                                        r.view().changedAt(),
                                        false),
                                currencyAt(
                                        currencies.get(r.view().targetId()),
                                        r.view().changedAt(),
                                        true)))
                .toList();
        return new PageImpl<>(items, pageable, total);
    }

    /** 대상마다 통화가 바뀐 기록, 바꾼 시각 순. 원화로 처음 넣은 금액은 통화 기록이 없다(기본값은 남기지 않는다). */
    private Map<UUID, List<CurrencyChange>> currencyChanges(List<UUID> targetIds) {
        Map<UUID, List<CurrencyChange>> changes = new HashMap<>();
        jdbc.sql("""
                        SELECT target_id, changed_at, new_value
                        FROM cost.cost_changes
                        WHERE field_name = 'currency' AND target_id IN (:ids)
                        ORDER BY changed_at, id
                        """)
                .param("ids", targetIds)
                .query((rs, n) -> changes.computeIfAbsent(
                                rs.getObject("target_id", UUID.class), id -> new ArrayList<>())
                        .add(new CurrencyChange(
                                rs.getObject("changed_at", OffsetDateTime.class), rs.getString("new_value"))))
                .list();
        return changes;
    }

    /** 그 시각의 통화: 그때까지(inclusive면 그 시각 포함) 마지막으로 바뀐 통화. 기록이 없거나 비웠으면 원화. */
    private static String currencyAt(List<CurrencyChange> changes, OffsetDateTime at, boolean inclusive) {
        String currency = null;
        if (changes != null) {
            for (CurrencyChange change : changes) {
                int order = change.changedAt().compareTo(at);
                if (order < 0 || (inclusive && order == 0)) {
                    currency = change.newValue();
                }
            }
        }
        return currency == null ? "KRW" : currency;
    }

    private record CurrencyChange(OffsetDateTime changedAt, String newValue) {}

    private record Row(CostChangeView view) {}

    private static OffsetDateTime startOf(LocalDate date) {
        return date.atStartOfDay(SEOUL).toOffsetDateTime();
    }

    private static Row row(ResultSet rs, int rowNum) throws SQLException {
        String type = rs.getString("target_type");
        UUID targetId = rs.getObject("target_id", UUID.class);
        String label = null;
        Link link = null;
        switch (type) {
            case "LINE_PRICE" -> {
                UUID documentId = rs.getObject("document_id", UUID.class);
                if (documentId != null) {
                    String documentNo = rs.getString("document_no");
                    label = "%s %d번 · %s %s"
                            .formatted(
                                    documentNo == null ? "번호 없음" : documentNo,
                                    rs.getInt("line_no"),
                                    rs.getString("item_code"),
                                    rs.getString("product_name"));
                    link = new Link("TRADE_DOCUMENT", documentId);
                }
            }
            case "EXTRA_COST" -> {
                UUID projectId = rs.getObject("extra_project_id", UUID.class);
                if (projectId != null) {
                    label = "%s · %s · %s"
                            .formatted(
                                    rs.getString("project_code"),
                                    COST_TYPES.getOrDefault(rs.getString("cost_type"), rs.getString("cost_type")),
                                    rs.getObject("cost_date", LocalDate.class));
                    link = new Link("PROJECT", projectId);
                }
            }
            case "LOAN_FEE" -> {
                if (rs.getString("loan_no") != null) {
                    label = rs.getString("loan_no");
                    link = new Link("LOAN", targetId);
                }
            }
            case "OPENING_COST", "UNPLANNED_RECEIPT_COST" -> {
                UUID transactionId = rs.getObject("transaction_id", UUID.class);
                if (transactionId != null) {
                    label = "%s · %s %s"
                            .formatted(
                                    rs.getString("transaction_no"),
                                    rs.getString("item_code_snapshot"),
                                    rs.getString("product_name_snapshot"));
                    link = new Link("STOCK_TRANSACTION", transactionId);
                }
            }
            default -> {}
        }
        String[] names = (String[]) rs.getArray("field_names").getArray();
        String[] olds = (String[]) rs.getArray("old_values").getArray();
        String[] news = (String[]) rs.getArray("new_values").getArray();
        List<Field> fields = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            fields.add(new Field(names[i], olds[i], news[i]));
        }
        return new Row(new CostChangeView(
                rs.getObject("id", UUID.class),
                type,
                targetId,
                label == null ? type + " " + targetId : label,
                link,
                null,
                null,
                fields,
                rs.getString("reason"),
                new UserRef(rs.getObject("changed_by", UUID.class), rs.getString("changed_by_name")),
                rs.getObject("changed_at", OffsetDateTime.class)));
    }
}
