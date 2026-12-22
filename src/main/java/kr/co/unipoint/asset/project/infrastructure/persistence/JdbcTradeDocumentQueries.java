package kr.co.unipoint.asset.project.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.common.api.SortColumns;
import kr.co.unipoint.asset.project.application.ComparisonSourceLine;
import kr.co.unipoint.asset.project.application.PurchaseSalesComparisonView.ComparisonLine;
import kr.co.unipoint.asset.project.application.Refs.PartnerRef;
import kr.co.unipoint.asset.project.application.Refs.ProductRef;
import kr.co.unipoint.asset.project.application.Refs.ProjectRef;
import kr.co.unipoint.asset.project.application.Refs.TradeDocumentRef;
import kr.co.unipoint.asset.project.application.Refs.UserRef;
import kr.co.unipoint.asset.project.application.TradeDocumentFilter;
import kr.co.unipoint.asset.project.application.TradeDocumentQueries;
import kr.co.unipoint.asset.project.application.TradeDocumentView;
import kr.co.unipoint.asset.project.application.TradeDocumentView.TradeDocumentProgress;
import kr.co.unipoint.asset.project.application.TradeLineView;
import kr.co.unipoint.asset.project.domain.TradeDocumentStatus;
import kr.co.unipoint.asset.project.domain.TradeRoute;
import kr.co.unipoint.asset.project.domain.TradeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 거래 문서 화면의 {@code project.trade_documents}·{@code trade_lines} 읽기 (테이블 정의서 5.4·5.5). 프로젝트·거래처·제품·사람 이름은 JOIN한다.
 * 프로젝트·거래처 조건은 {@code ix_trade_documents_project_id}·{@code ix_trade_documents_partner_id}, 제품 조건은 {@code
 * ix_trade_lines_product_id}, 품목은 {@code ix_trade_lines_document_id}로 찾는다. 매입·매출 비교는 프로젝트 하나의 문서·품목이라
 * {@code ix_trade_documents_project_id} → {@code ix_trade_lines_document_id}로 찾는다.
 */
@Component
class JdbcTradeDocumentQueries implements TradeDocumentQueries {

    @Override
    public Map<UUID, String> documentNos(Collection<UUID> ids) {
        return jdbc
                .sql(
                        "SELECT id, document_no FROM project.trade_documents WHERE id IN (:ids) AND document_no IS NOT NULL")
                .param("ids", ids)
                .query((rs, n) -> Map.entry(rs.getObject("id", UUID.class), rs.getString("document_no")))
                .list()
                .stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private static final String FROM = """
            FROM project.trade_documents d
            JOIN project.projects p ON p.id = d.project_id
            JOIN partner.partners pa ON pa.id = d.partner_id
            LEFT JOIN auth.users du ON du.id = d.deleted_by
            LEFT JOIN project.trade_documents src ON src.id = d.copied_from_document_id
            CROSS JOIN LATERAL (
                SELECT coalesce(sum(l.quantity), 0) AS quantity,
                       coalesce(sum(l.opening_fulfilled_quantity + l.fulfilled_quantity), 0) AS fulfilled,
                       coalesce(sum(l.closed_quantity), 0) AS closed
                FROM project.trade_lines l
                WHERE l.document_id = d.id AND l.deleted_at IS NULL) lp
            """;

    private static final String COLUMNS = """
            SELECT d.id, d.project_id, p.project_code, p.project_name, d.trade_type, d.partner_id, pa.partner_name,
                   d.document_no, d.document_date, d.status, d.note, d.created_at, d.updated_at,
                   d.deleted_at, d.deleted_by, du.name AS deleted_by_name, d.version,
                   d.copied_from_document_id, src.document_no AS src_document_no, src.trade_type AS src_trade_type,
                   src.status AS src_status,
                   lp.quantity AS progress_quantity, lp.fulfilled AS progress_fulfilled, lp.closed AS progress_closed
            """;

    private static final String REMAINING =
            "(l.quantity - l.opening_fulfilled_quantity - l.fulfilled_quantity - l.closed_quantity)";

    /** 거래 문서 목록에서 정렬할 수 있는 항목 (API 목록 "거래 문서 목록"). */
    static final SortColumns SORT = new SortColumns(
            Map.of(
                    "documentDate", "d.document_date",
                    "documentNo", "d.document_no",
                    "createdAt", "d.created_at",
                    "deletedAt", "d.deleted_at"),
            "d.id");

    private final JdbcClient jdbc;

    JdbcTradeDocumentQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Page<TradeDocumentView> findPage(TradeDocumentFilter filter, Pageable pageable) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        if (filter.projectId() != null) {
            conditions.add("d.project_id = :projectId");
            params.put("projectId", filter.projectId());
        }
        if (!filter.tradeTypes().isEmpty()) {
            conditions.add("d.trade_type IN (:tradeTypes)");
            params.put(
                    "tradeTypes",
                    filter.tradeTypes().stream().map(TradeType::name).toList());
        }
        if (filter.partnerId() != null) {
            conditions.add("d.partner_id = :partnerId");
            params.put("partnerId", filter.partnerId());
        }
        if (!filter.statuses().isEmpty()) {
            conditions.add("d.status IN (:statuses)");
            params.put(
                    "statuses",
                    filter.statuses().stream().map(TradeDocumentStatus::name).toList());
        }
        if (filter.documentNo() != null) {
            conditions.add("d.document_no ILIKE :documentNo ESCAPE '\\'");
            params.put("documentNo", "%" + escapeLike(filter.documentNo()) + "%");
            params.put("exact", filter.documentNo());
        }
        if (filter.documentDateFrom() != null) {
            conditions.add("d.document_date >= :dateFrom");
            params.put("dateFrom", filter.documentDateFrom());
        }
        if (filter.documentDateTo() != null) {
            conditions.add("d.document_date <= :dateTo");
            params.put("dateTo", filter.documentDateTo());
        }
        // 제품·경로 조건과 잔량은 같은 품목에서 본다(직납 잔량만 남은 문서가 입고·출고할 문서에 나오지 않게).
        String line = "l.document_id = d.id AND l.deleted_at IS NULL";
        if (filter.productId() != null) {
            line += " AND l.product_id = :productId";
            params.put("productId", filter.productId());
        }
        if (filter.route() != null) {
            line += " AND l.route = :route";
            params.put("route", filter.route().name());
        }
        if (filter.productId() != null || filter.route() != null) {
            conditions.add("EXISTS (SELECT 1 FROM project.trade_lines l WHERE " + line + ")");
        }
        if (filter.hasRemaining() != null) {
            conditions.add((filter.hasRemaining() ? "" : "NOT ") + "EXISTS (SELECT 1 FROM project.trade_lines l WHERE "
                    + line + " AND " + REMAINING + " > 0)");
        }
        if (filter.fulfilled() != null) {
            // 대차 거래 전환이 막는 것과 같은 기준(기준일 이전 처리는 빼고 처리 수량).
            conditions.add((filter.fulfilled() ? "" : "NOT ")
                    + "EXISTS (SELECT 1 FROM project.trade_lines f WHERE f.document_id = d.id AND f.deleted_at IS NULL"
                    + " AND f.fulfilled_quantity > 0)");
        }
        if (filter.priceMissingIds() != null) {
            // 배열 하나로 넘긴다(문서가 많아도 바인딩 개수 제한에 걸리지 않게).
            conditions.add("d.id = ANY(CAST(:priceMissingIds AS uuid[]))");
            params.put(
                    "priceMissingIds",
                    filter.priceMissingIds().stream().map(UUID::toString).toArray(String[]::new));
        }
        String where = (filter.deleted() ? "d.deleted_at IS NOT NULL\n" : "d.deleted_at IS NULL\n")
                + conditions.stream().map(c -> "AND " + c + "\n").reduce("", String::concat);
        String orderBy = SORT.orderBy(
                pageable.getSort(), filter.documentNo() == null ? null : "lower(d.document_no) = lower(:exact)");

        long total = jdbc.sql("SELECT count(*) FROM project.trade_documents d WHERE " + where)
                .params(params)
                .query(Long.class)
                .single();
        List<TradeDocumentView> items = total == 0
                ? List.of()
                : jdbc.sql(COLUMNS + FROM + "WHERE " + where + orderBy + " LIMIT :limit OFFSET :offset")
                        .params(params)
                        .param("limit", pageable.getPageSize())
                        .param("offset", pageable.getOffset())
                        .query(JdbcTradeDocumentQueries::document)
                        .list();
        return new PageImpl<>(items, pageable, total);
    }

    @Override
    public Optional<TradeDocumentView> findById(UUID id) {
        return jdbc.sql(COLUMNS + FROM + "WHERE d.id = :id")
                .param("id", id)
                .query(JdbcTradeDocumentQueries::document)
                .optional();
    }

    private static final String LINE_COLUMNS = """
            SELECT l.id, l.document_id, l.line_no, l.product_id, pr.item_code, pr.product_name, pr.unit, l.quantity,
                   l.opening_fulfilled_quantity, l.fulfilled_quantity, l.closed_quantity,
                   %s AS remaining_quantity, l.closed_reason, l.route, l.note, l.version
            FROM project.trade_lines l
            JOIN product.products pr ON pr.id = l.product_id
            """.formatted(REMAINING);

    @Override
    public List<TradeLineView> findLines(UUID documentId) {
        return jdbc.sql(LINE_COLUMNS + "WHERE l.document_id = :documentId AND l.deleted_at IS NULL ORDER BY l.line_no")
                .param("documentId", documentId)
                .query(JdbcTradeDocumentQueries::line)
                .list();
    }

    @Override
    public Map<UUID, List<TradeLineView>> findLinesByDocument(Collection<UUID> documentIds) {
        if (documentIds.isEmpty()) {
            return Map.of();
        }
        // 배열 하나로 넘긴다(문서가 많아도 바인딩 개수 제한에 걸리지 않게). ix_trade_lines_document_id로 찾는다.
        Map<UUID, List<TradeLineView>> byDocument = new HashMap<>();
        jdbc.sql(LINE_COLUMNS
                        + "WHERE l.document_id = ANY(CAST(:ids AS uuid[])) AND l.deleted_at IS NULL"
                        + " ORDER BY l.document_id, l.line_no")
                .param("ids", documentIds.stream().map(UUID::toString).toArray(String[]::new))
                .query((rs, rowNum) -> Map.entry(rs.getObject("document_id", UUID.class), line(rs, rowNum)))
                .list()
                .forEach(e -> byDocument
                        .computeIfAbsent(e.getKey(), k -> new ArrayList<>())
                        .add(e.getValue()));
        return byDocument;
    }

    private static TradeLineView line(ResultSet rs, int rowNum) throws SQLException {
        return new TradeLineView(
                rs.getObject("id", UUID.class),
                rs.getInt("line_no"),
                new ProductRef(
                        rs.getObject("product_id", UUID.class),
                        rs.getString("item_code"),
                        rs.getString("product_name"),
                        rs.getString("unit")),
                rs.getInt("quantity"),
                rs.getInt("opening_fulfilled_quantity"),
                rs.getInt("fulfilled_quantity"),
                rs.getInt("closed_quantity"),
                rs.getInt("remaining_quantity"),
                rs.getString("closed_reason"),
                TradeRoute.valueOf(rs.getString("route")),
                rs.getString("note"),
                rs.getInt("version"));
    }

    @Override
    public List<ComparisonSourceLine> findComparisonLines(
            UUID projectId, UUID purchaseDocumentId, UUID salesDocumentId) {
        StringBuilder sql = new StringBuilder("""
                SELECT l.id, l.line_no, l.quantity - l.closed_quantity AS quantity,
                       l.product_id, pr.item_code, pr.product_name, pr.unit,
                       d.id AS document_id, d.document_no, d.trade_type, d.status
                FROM project.trade_documents d
                JOIN project.trade_lines l ON l.document_id = d.id AND l.deleted_at IS NULL
                JOIN product.products pr ON pr.id = l.product_id
                WHERE d.project_id = :projectId AND d.deleted_at IS NULL AND d.status <> 'CANCELLED'
                  AND l.quantity - l.closed_quantity > 0
                """);
        Map<String, Object> params = new HashMap<>();
        params.put("projectId", projectId);
        if (purchaseDocumentId != null) {
            sql.append("  AND (d.trade_type = 'SALES' OR d.id = :purchaseDocumentId) ");
            params.put("purchaseDocumentId", purchaseDocumentId);
        }
        if (salesDocumentId != null) {
            sql.append("  AND (d.trade_type <> 'SALES' OR d.id = :salesDocumentId) ");
            params.put("salesDocumentId", salesDocumentId);
        }
        sql.append("ORDER BY pr.item_code, d.document_no NULLS LAST, d.id, l.line_no");
        return jdbc.sql(sql.toString())
                .params(params)
                .query((rs, rowNum) -> new ComparisonSourceLine(
                        new ProductRef(
                                rs.getObject("product_id", UUID.class),
                                rs.getString("item_code"),
                                rs.getString("product_name"),
                                rs.getString("unit")),
                        new ComparisonLine(
                                rs.getObject("id", UUID.class),
                                rs.getInt("line_no"),
                                new TradeDocumentRef(
                                        rs.getObject("document_id", UUID.class),
                                        rs.getString("document_no"),
                                        TradeType.valueOf(rs.getString("trade_type")),
                                        TradeDocumentStatus.valueOf(rs.getString("status"))),
                                rs.getInt("quantity"))))
                .list();
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static TradeDocumentView document(ResultSet rs, int rowNum) throws SQLException {
        UUID deletedBy = rs.getObject("deleted_by", UUID.class);
        UUID copiedFrom = rs.getObject("copied_from_document_id", UUID.class);
        return new TradeDocumentView(
                rs.getObject("id", UUID.class),
                new ProjectRef(
                        rs.getObject("project_id", UUID.class),
                        rs.getString("project_code"),
                        rs.getString("project_name")),
                TradeType.valueOf(rs.getString("trade_type")),
                new PartnerRef(rs.getObject("partner_id", UUID.class), rs.getString("partner_name")),
                rs.getString("document_no"),
                rs.getObject("document_date", LocalDate.class),
                TradeDocumentStatus.valueOf(rs.getString("status")),
                rs.getString("note"),
                copiedFrom == null
                        ? null
                        : new TradeDocumentRef(
                                copiedFrom,
                                rs.getString("src_document_no"),
                                TradeType.valueOf(rs.getString("src_trade_type")),
                                TradeDocumentStatus.valueOf(rs.getString("src_status"))),
                null,
                seoul(rs.getObject("created_at", OffsetDateTime.class)),
                seoul(rs.getObject("updated_at", OffsetDateTime.class)),
                seoul(rs.getObject("deleted_at", OffsetDateTime.class)),
                deletedBy == null ? null : new UserRef(deletedBy, rs.getString("deleted_by_name")),
                rs.getInt("version"),
                new TradeDocumentProgress(
                        rs.getInt("progress_quantity"), rs.getInt("progress_fulfilled"), rs.getInt("progress_closed")));
    }

    private static OffsetDateTime seoul(OffsetDateTime value) {
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }
}
