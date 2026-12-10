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

    private static final String FROM = """
            FROM cost.cost_changes c
            LEFT JOIN project.trade_lines tl ON c.target_type = 'LINE_PRICE' AND tl.id = c.target_id
            LEFT JOIN project.trade_documents td ON td.id = tl.document_id
            LEFT JOIN product.products tp ON tp.id = tl.product_id
            LEFT JOIN cost.extra_costs ec ON c.target_type = 'EXTRA_COST' AND ec.id = c.target_id
            LEFT JOIN project.projects ep ON ep.id = ec.project_id
            LEFT JOIN loan.loan_documents ld ON c.target_type = 'LOAN_FEE' AND ld.id = c.target_id
            LEFT JOIN inventory.ledger_entries le ON c.target_type = 'OPENING_COST' AND le.id = c.target_id
            LEFT JOIN inventory.stock_transactions st ON st.id = le.transaction_id
            LEFT JOIN auth.users u ON u.id = c.changed_by
            WHERE TRUE
            """;

    private static final String SELECT = """
            SELECT c.*, u.name AS changed_by_name, tl.document_id, tl.line_no, td.document_no, tp.item_code,
                   tp.product_name, ec.project_id AS extra_project_id, ep.project_code, ec.cost_type, ec.cost_date,
                   ld.loan_no, le.transaction_id, st.transaction_no, le.item_code_snapshot, le.product_name_snapshot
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
        String where = FROM + conditions.stream().map(c -> " AND " + c).reduce("", String::concat);
        long total = jdbc.sql("SELECT count(*) " + where)
                .params(params)
                .query(Long.class)
                .single();
        if (total == 0) {
            return new PageImpl<>(List.of(), pageable, 0);
        }
        List<CostChangeView> items = jdbc.sql(
                        SELECT + where + " ORDER BY c.changed_at DESC, c.id DESC LIMIT :limit OFFSET :offset")
                .params(params)
                .param("limit", pageable.getPageSize())
                .param("offset", pageable.getOffset())
                .query(JdbcCostChangeQueries::view)
                .list();
        return new PageImpl<>(items, pageable, total);
    }

    private static OffsetDateTime startOf(LocalDate date) {
        return date.atStartOfDay(SEOUL).toOffsetDateTime();
    }

    private static CostChangeView view(ResultSet rs, int rowNum) throws SQLException {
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
            case "OPENING_COST" -> {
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
        return new CostChangeView(
                rs.getObject("id", UUID.class),
                type,
                targetId,
                label == null ? type + " " + targetId : label,
                link,
                rs.getString("field_name"),
                rs.getString("old_value"),
                rs.getString("new_value"),
                rs.getString("reason"),
                new UserRef(rs.getObject("changed_by", UUID.class), rs.getString("changed_by_name")),
                rs.getObject("changed_at", OffsetDateTime.class));
    }
}
