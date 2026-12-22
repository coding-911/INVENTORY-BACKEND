package kr.co.unipoint.asset.loan.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.SortColumns;
import kr.co.unipoint.asset.loan.application.LoanChangeView;
import kr.co.unipoint.asset.loan.application.LoanDocumentView;
import kr.co.unipoint.asset.loan.application.LoanFilter;
import kr.co.unipoint.asset.loan.application.LoanLineView;
import kr.co.unipoint.asset.loan.application.LoanQueries;
import kr.co.unipoint.asset.loan.application.LoanSettlementView;
import kr.co.unipoint.asset.loan.application.Refs.ConvertedDocumentRef;
import kr.co.unipoint.asset.loan.application.Refs.EquipmentRef;
import kr.co.unipoint.asset.loan.application.Refs.LoanTransactionRef;
import kr.co.unipoint.asset.loan.application.Refs.PartnerRef;
import kr.co.unipoint.asset.loan.application.Refs.ProductRef;
import kr.co.unipoint.asset.loan.application.Refs.ProjectRef;
import kr.co.unipoint.asset.loan.application.Refs.UserRef;
import kr.co.unipoint.asset.loan.domain.LoanApprovalStatus;
import kr.co.unipoint.asset.loan.domain.LoanDirection;
import kr.co.unipoint.asset.loan.domain.LoanStatus;
import kr.co.unipoint.asset.loan.domain.SettlementMethod;
import kr.co.unipoint.asset.loan.domain.SettlementStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 대차 문서 화면의 {@code loan.loan_documents}·{@code loan_lines}·{@code loan_document_changes} 읽기 (테이블 정의서 5.9). 거래처·프로젝트·제품·사람
 * 이름은 JOIN한다. 거래처·프로젝트 조건은 {@code ix_loan_documents_partner_id}·{@code ix_loan_documents_project_id}, 제품 조건은 {@code
 * ix_loan_lines_product_id}, 품목은 {@code ix_loan_lines_loan_id}, 이력은 {@code ix_loan_document_changes_loan_id}로 찾는다. 기한 지남은
 * 문서 수가 적어 따로 인덱스를 두지 않는다.
 */
@Component
class JdbcLoanQueries implements LoanQueries {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private static final String FROM = """
            FROM loan.loan_documents d
            JOIN partner.partners pa ON pa.id = d.partner_id
            LEFT JOIN project.projects p ON p.id = d.project_id
            LEFT JOIN auth.users cu ON cu.id = d.created_by
            LEFT JOIN auth.users au ON au.id = d.approved_by
            LEFT JOIN auth.users du ON du.id = d.deleted_by
            LEFT JOIN project.trade_documents ct ON ct.id = d.converted_trade_document_id
            """;

    private static final String COLUMNS = """
            SELECT d.id, d.loan_no, d.direction, d.partner_id, pa.partner_name, d.project_id, p.project_code,
                   p.project_name, d.settlement_method, d.due_date,
                   CASE WHEN d.status = 'OPEN' AND d.due_date < :today THEN :today - d.due_date END AS overdue_days,
                   d.status, d.pre_cutover, d.approval_status, d.approved_by, au.name AS approved_by_name,
                   d.approved_at, d.note, d.created_at, d.created_by, cu.name AS created_by_name, d.updated_at,
                   d.deleted_at, d.deleted_by, du.name AS deleted_by_name, d.version,
                   d.converted_trade_document_id, ct.document_no AS converted_document_no,
                   ct.trade_type AS converted_trade_type
            """;

    /** 대차 문서 목록에서 정렬할 수 있는 항목 (API 목록 "대차 문서 목록"). */
    static final SortColumns SORT = new SortColumns(
            Map.of(
                    "createdAt", "d.created_at",
                    "loanNo", "d.loan_no",
                    "dueDate", "d.due_date",
                    "deletedAt", "d.deleted_at"),
            "d.id");

    private final JdbcClient jdbc;

    JdbcLoanQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Page<LoanDocumentView> findPage(LoanFilter filter, LocalDate today, Pageable pageable) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        params.put("today", today);
        if (filter.direction() != null) {
            conditions.add("d.direction = :direction");
            params.put("direction", filter.direction().name());
        }
        if (filter.partnerId() != null) {
            conditions.add("d.partner_id = :partnerId");
            params.put("partnerId", filter.partnerId());
        }
        if (filter.projectId() != null) {
            conditions.add("d.project_id = :projectId");
            params.put("projectId", filter.projectId());
        }
        if (!filter.statuses().isEmpty()) {
            conditions.add("d.status IN (:statuses)");
            params.put(
                    "statuses", filter.statuses().stream().map(LoanStatus::name).toList());
        }
        if (filter.settlementMethod() != null) {
            conditions.add("d.settlement_method = :settlementMethod");
            params.put("settlementMethod", filter.settlementMethod().name());
        }
        if (filter.overdue()) {
            conditions.add("d.status = 'OPEN' AND d.due_date < :today");
        }
        if (filter.productId() != null) {
            conditions.add("EXISTS (SELECT 1 FROM loan.loan_lines l WHERE l.loan_id = d.id AND l.deleted_at IS NULL"
                    + " AND l.product_id = :productId)");
            params.put("productId", filter.productId());
        }
        if (filter.loanNo() != null) {
            conditions.add("d.loan_no ILIKE :loanNo ESCAPE '\\'");
            params.put("loanNo", "%" + escapeLike(filter.loanNo()) + "%");
            params.put("exact", filter.loanNo());
        }
        String where = (filter.deleted() ? "d.deleted_at IS NOT NULL\n" : "d.deleted_at IS NULL\n")
                + conditions.stream().map(c -> "AND " + c + "\n").reduce("", String::concat);
        String orderBy =
                SORT.orderBy(pageable.getSort(), filter.loanNo() == null ? null : "lower(d.loan_no) = lower(:exact)");

        long total = jdbc.sql("SELECT count(*) FROM loan.loan_documents d WHERE " + where)
                .params(params)
                .query(Long.class)
                .single();
        List<LoanDocumentView> items = total == 0
                ? List.of()
                : jdbc.sql(COLUMNS + FROM + "WHERE " + where + orderBy + " LIMIT :limit OFFSET :offset")
                        .params(params)
                        .param("limit", pageable.getPageSize())
                        .param("offset", pageable.getOffset())
                        .query(JdbcLoanQueries::document)
                        .list();
        return new PageImpl<>(items, pageable, total);
    }

    @Override
    public Optional<LoanDocumentView> findById(UUID id, LocalDate today) {
        return jdbc.sql(COLUMNS + FROM + "WHERE d.id = :id")
                .param("id", id)
                .param("today", today)
                .query(JdbcLoanQueries::document)
                .optional();
    }

    @Override
    public Map<UUID, List<LoanLineView>> findLines(Collection<UUID> loanIds) {
        Map<UUID, List<LoanLineView>> result = new LinkedHashMap<>();
        if (loanIds.isEmpty()) {
            return result;
        }
        jdbc.sql("""
                        SELECT l.loan_id, l.id, l.line_no, l.product_id, pr.item_code, pr.product_name, pr.unit, l.quantity,
                               l.moved_quantity, l.settled_quantity, l.note
                        FROM loan.loan_lines l
                        JOIN product.products pr ON pr.id = l.product_id
                        WHERE l.loan_id IN (:ids) AND l.deleted_at IS NULL
                        ORDER BY l.loan_id, l.line_no
                        """).param("ids", loanIds).query((ResultSet rs) -> {
            int quantity = rs.getInt("quantity");
            int settled = rs.getInt("settled_quantity");
            result.computeIfAbsent(rs.getObject("loan_id", UUID.class), k -> new ArrayList<>())
                    .add(new LoanLineView(
                            rs.getObject("id", UUID.class),
                            rs.getInt("line_no"),
                            new ProductRef(
                                    rs.getObject("product_id", UUID.class),
                                    rs.getString("item_code"),
                                    rs.getString("product_name"),
                                    rs.getString("unit")),
                            quantity,
                            rs.getInt("moved_quantity"),
                            settled,
                            quantity - settled,
                            rs.getString("note")));
        });
        return result;
    }

    @Override
    public List<LoanChangeView> findChanges(UUID loanId) {
        return jdbc.sql("""
                        SELECT l.line_no, c.field_name, c.reason, c.changed_by, u.name AS changed_by_name, c.changed_at,
                               CASE c.field_name
                                   WHEN 'partnerId' THEN COALESCE(opa.partner_name, c.old_value)
                                   WHEN 'projectId' THEN COALESCE(opj.project_code || ' ' || opj.project_name, c.old_value)
                                   WHEN 'productId' THEN COALESCE(opr.item_code || ' ' || opr.product_name, c.old_value)
                                   ELSE c.old_value
                               END AS old_value,
                               CASE c.field_name
                                   WHEN 'partnerId' THEN COALESCE(npa.partner_name, c.new_value)
                                   WHEN 'projectId' THEN COALESCE(npj.project_code || ' ' || npj.project_name, c.new_value)
                                   WHEN 'productId' THEN COALESCE(npr.item_code || ' ' || npr.product_name, c.new_value)
                                   ELSE c.new_value
                               END AS new_value
                        FROM loan.loan_document_changes c
                        LEFT JOIN loan.loan_lines l ON l.id = c.line_id
                        LEFT JOIN auth.users u ON u.id = c.changed_by
                        LEFT JOIN partner.partners opa
                               ON opa.id = CASE WHEN c.field_name = 'partnerId' THEN c.old_value::uuid END
                        LEFT JOIN partner.partners npa
                               ON npa.id = CASE WHEN c.field_name = 'partnerId' THEN c.new_value::uuid END
                        LEFT JOIN project.projects opj
                               ON opj.id = CASE WHEN c.field_name = 'projectId' THEN c.old_value::uuid END
                        LEFT JOIN project.projects npj
                               ON npj.id = CASE WHEN c.field_name = 'projectId' THEN c.new_value::uuid END
                        LEFT JOIN product.products opr
                               ON opr.id = CASE WHEN c.field_name = 'productId' THEN c.old_value::uuid END
                        LEFT JOIN product.products npr
                               ON npr.id = CASE WHEN c.field_name = 'productId' THEN c.new_value::uuid END
                        WHERE c.loan_id = :id
                        ORDER BY c.changed_at, c.id
                        """)
                .param("id", loanId)
                .query((rs, rowNum) -> new LoanChangeView(
                        (Integer) rs.getObject("line_no"),
                        rs.getString("field_name"),
                        rs.getString("old_value"),
                        rs.getString("new_value"),
                        rs.getString("reason"),
                        new UserRef(rs.getObject("changed_by", UUID.class), rs.getString("changed_by_name")),
                        seoul(rs.getObject("changed_at", OffsetDateTime.class))))
                .list();
    }

    @Override
    public List<LoanSettlementView> findSettlements(UUID loanId) {
        return jdbc.sql("""
                        SELECT s.id, l.line_no, s.settled_product_id, pr.item_code, pr.product_name, pr.unit, s.equipment_id,
                               e.serial_no, s.quantity, s.method, s.status, s.settled_date, s.transaction_id,
                               t.transaction_no, s.trade_document_id, td.document_no, td.trade_type, s.note,
                               s.cancel_reason, s.review_request_id, s.created_at, s.created_by,
                               u.name AS created_by_name
                        FROM loan.loan_settlements s
                        JOIN loan.loan_lines l ON l.id = s.loan_line_id
                        JOIN product.products pr ON pr.id = s.settled_product_id
                        LEFT JOIN equipment.equipment e ON e.id = s.equipment_id
                        LEFT JOIN inventory.stock_transactions t ON t.id = s.transaction_id
                        LEFT JOIN project.trade_documents td ON td.id = s.trade_document_id
                        LEFT JOIN auth.users u ON u.id = s.created_by
                        WHERE l.loan_id = :id
                        ORDER BY s.created_at, s.id
                        """)
                .param("id", loanId)
                .query((rs, rowNum) -> {
                    UUID equipmentId = rs.getObject("equipment_id", UUID.class);
                    UUID transactionId = rs.getObject("transaction_id", UUID.class);
                    UUID tradeDocumentId = rs.getObject("trade_document_id", UUID.class);
                    return new LoanSettlementView(
                            rs.getObject("id", UUID.class),
                            rs.getInt("line_no"),
                            new ProductRef(
                                    rs.getObject("settled_product_id", UUID.class),
                                    rs.getString("item_code"),
                                    rs.getString("product_name"),
                                    rs.getString("unit")),
                            equipmentId == null ? null : new EquipmentRef(equipmentId, rs.getString("serial_no")),
                            rs.getInt("quantity"),
                            SettlementMethod.valueOf(rs.getString("method")),
                            SettlementStatus.valueOf(rs.getString("status")),
                            rs.getObject("settled_date", LocalDate.class),
                            transactionId == null
                                    ? null
                                    : new LoanTransactionRef(transactionId, rs.getString("transaction_no")),
                            tradeDocumentId == null
                                    ? null
                                    : new ConvertedDocumentRef(
                                            tradeDocumentId, rs.getString("document_no"), rs.getString("trade_type")),
                            rs.getString("note"),
                            rs.getString("cancel_reason"),
                            rs.getObject("review_request_id", UUID.class),
                            seoul(rs.getObject("created_at", OffsetDateTime.class)),
                            new UserRef(rs.getObject("created_by", UUID.class), rs.getString("created_by_name")));
                })
                .list();
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static LoanDocumentView document(ResultSet rs, int rowNum) throws SQLException {
        UUID projectId = rs.getObject("project_id", UUID.class);
        UUID approvedBy = rs.getObject("approved_by", UUID.class);
        UUID deletedBy = rs.getObject("deleted_by", UUID.class);
        UUID converted = rs.getObject("converted_trade_document_id", UUID.class);
        String approvalStatus = rs.getString("approval_status");
        return new LoanDocumentView(
                rs.getObject("id", UUID.class),
                rs.getString("loan_no"),
                LoanDirection.valueOf(rs.getString("direction")),
                new PartnerRef(rs.getObject("partner_id", UUID.class), rs.getString("partner_name")),
                projectId == null
                        ? null
                        : new ProjectRef(projectId, rs.getString("project_code"), rs.getString("project_name")),
                SettlementMethod.valueOf(rs.getString("settlement_method")),
                rs.getObject("due_date", LocalDate.class),
                (Integer) rs.getObject("overdue_days"),
                LoanStatus.valueOf(rs.getString("status")),
                rs.getBoolean("pre_cutover"),
                approvalStatus == null
                        ? null
                        : new LoanDocumentView.Approval(
                                LoanApprovalStatus.valueOf(approvalStatus),
                                approvedBy == null ? null : new UserRef(approvedBy, rs.getString("approved_by_name")),
                                seoul(rs.getObject("approved_at", OffsetDateTime.class))),
                rs.getString("note"),
                null,
                null,
                null,
                converted == null
                        ? null
                        : new ConvertedDocumentRef(
                                converted, rs.getString("converted_document_no"), rs.getString("converted_trade_type")),
                seoul(rs.getObject("created_at", OffsetDateTime.class)),
                new UserRef(rs.getObject("created_by", UUID.class), rs.getString("created_by_name")),
                seoul(rs.getObject("updated_at", OffsetDateTime.class)),
                seoul(rs.getObject("deleted_at", OffsetDateTime.class)),
                deletedBy == null ? null : new UserRef(deletedBy, rs.getString("deleted_by_name")),
                rs.getInt("version"),
                null);
    }

    private static OffsetDateTime seoul(OffsetDateTime value) {
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }
}
