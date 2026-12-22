package kr.co.unipoint.asset.delivery.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.common.api.SortColumns;
import kr.co.unipoint.asset.delivery.application.DeliveryFilter;
import kr.co.unipoint.asset.delivery.application.DeliveryQueries;
import kr.co.unipoint.asset.delivery.application.DeliverySummary;
import kr.co.unipoint.asset.delivery.application.DeliveryView;
import kr.co.unipoint.asset.delivery.application.DeliveryView.BundleRef;
import kr.co.unipoint.asset.delivery.application.DeliveryView.EquipmentRef;
import kr.co.unipoint.asset.delivery.application.DeliveryView.PartnerRef;
import kr.co.unipoint.asset.delivery.application.DeliveryView.ProductRef;
import kr.co.unipoint.asset.delivery.application.DeliveryView.ProjectRef;
import kr.co.unipoint.asset.delivery.application.DeliveryView.PurchaseLineRef;
import kr.co.unipoint.asset.delivery.application.DeliveryView.SalesDocumentRef;
import kr.co.unipoint.asset.delivery.application.DeliveryView.SalesLineRef;
import kr.co.unipoint.asset.delivery.domain.DeliveryRoute;
import kr.co.unipoint.asset.delivery.domain.DeliveryStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link DeliveryQueries}의 JdbcClient 구현. 프로젝트·문서·거래처·제품·장비는 아래 모듈 테이블을 JOIN해 이름을 붙인다. 프로젝트·매출 문서·거래처·처리 묶음
 * 조건은 {@code ix_deliveries_*}로, 제품·매입 문서 조건은 회차마다 {@code ix_delivery_lines_delivery_id}로 품목을 보고, 납품일 정렬은 {@code ix_deliveries_delivery_date}로 찾는다. 한 페이지의 품목은 쿼리 하나로 읽는다.
 */
@Component
class JdbcDeliveryQueries implements DeliveryQueries {

    private static final String COLUMNS = """
            SELECT d.id, d.delivery_no, d.project_id, pj.project_code, pj.project_name,
                   d.sales_document_id, td.document_no, d.customer_partner_id, cp.partner_name,
                   d.delivery_date, d.place, d.route, d.bundle_id, b.bundle_code, b.bundle_name,
                   d.bundle_set_quantity, d.component_shortage, d.status, d.transaction_id, d.note, d.cancel_reason, d.version
            """;

    private static final String FROM = """
            FROM delivery.deliveries d
            JOIN project.projects pj ON pj.id = d.project_id
            LEFT JOIN project.trade_documents td ON td.id = d.sales_document_id
            JOIN partner.partners cp ON cp.id = d.customer_partner_id
            LEFT JOIN product.bundles b ON b.id = d.bundle_id
            """;

    /** 납품 현황에서 정렬할 수 있는 항목 (API 목록 "납품 현황"). */
    static final SortColumns SORT =
            new SortColumns(Map.of("deliveryDate", "d.delivery_date", "deliveryNo", "d.delivery_no"), "d.id DESC");

    private final JdbcClient jdbc;

    JdbcDeliveryQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<DeliveryView> find(UUID id) {
        return jdbc.sql(COLUMNS + FROM + "WHERE d.id = :id")
                .param("id", id)
                .query(JdbcDeliveryQueries::delivery)
                .optional()
                .map(d -> d.withLines(linesOf(List.of(d.id())).getOrDefault(d.id(), List.of()))
                        .withBundleComponents(
                                bundleComponentsOf(List.of(d.id())).getOrDefault(d.id(), List.of()))
                        .withReturns(returns(d.id())));
    }

    @Override
    public Page<DeliveryView> findPage(DeliveryFilter filter, Pageable pageable) {
        Map<String, Object> params = new HashMap<>();
        List<String> conditions = new ArrayList<>();
        conditions.add("d.status IN (:status)");
        params.put("status", filter.status().stream().map(Enum::name).toList());
        add(conditions, params, "d.project_id = :projectId", "projectId", filter.projectId());
        add(conditions, params, "d.sales_document_id = :salesDocumentId", "salesDocumentId", filter.salesDocumentId());
        add(conditions, params, "d.customer_partner_id = :customerId", "customerId", filter.customerId());
        add(
                conditions,
                params,
                "d.route = :route",
                "route",
                filter.route() == null ? null : filter.route().name());
        add(conditions, params, "d.delivery_date >= :from", "from", filter.deliveryDateFrom());
        add(conditions, params, "d.delivery_date <= :to", "to", filter.deliveryDateTo());
        add(conditions, params, "d.transaction_id = :transactionId", "transactionId", filter.transactionId());
        add(
                conditions,
                params,
                "EXISTS (SELECT 1 FROM delivery.delivery_lines dl WHERE dl.delivery_id = d.id AND dl.product_id = :productId)",
                "productId",
                filter.productId());
        add(conditions, params, """
                        EXISTS (SELECT 1 FROM delivery.delivery_lines dl
                                JOIN project.trade_lines pl ON pl.id = dl.purchase_line_id
                                WHERE dl.delivery_id = d.id AND pl.document_id = :purchaseDocumentId)""", "purchaseDocumentId", filter.purchaseDocumentId());
        String where = "WHERE " + String.join(" AND ", conditions) + "\n";
        long total = jdbc.sql("SELECT count(*) " + FROM + where)
                .params(params)
                .query(Long.class)
                .single();
        if (total == 0) {
            return new PageImpl<>(List.of(), pageable, 0);
        }
        List<DeliveryView> page = jdbc.sql(
                        COLUMNS + FROM + where + SORT.orderBy(pageable.getSort()) + " LIMIT :limit OFFSET :offset")
                .params(params)
                .param("limit", pageable.getPageSize())
                .param("offset", pageable.getOffset())
                .query(JdbcDeliveryQueries::delivery)
                .list();
        List<UUID> ids = page.stream().map(DeliveryView::id).toList();
        Map<UUID, List<DeliveryView.Line>> lines = linesOf(ids);
        Map<UUID, List<DeliveryView.Component>> components = bundleComponentsOf(ids);
        return new PageImpl<>(
                page.stream()
                        .map(d -> d.withLines(lines.getOrDefault(d.id(), List.of()))
                                .withBundleComponents(components.getOrDefault(d.id(), List.of())))
                        .toList(),
                pageable,
                total);
    }

    @Override
    public DeliverySummary summary(UUID salesDocumentId) {
        return new DeliverySummary(jdbc.sql("""
                        SELECT tl.id, tl.line_no, tl.product_id, p.item_code, p.product_name, p.unit, tl.quantity,
                               tl.opening_fulfilled_quantity + tl.fulfilled_quantity AS delivered,
                               tl.closed_quantity
                        FROM project.trade_lines tl
                        JOIN project.trade_documents td ON td.id = tl.document_id AND td.trade_type = 'SALES'
                        JOIN product.products p ON p.id = tl.product_id
                        WHERE tl.document_id = :id AND tl.deleted_at IS NULL
                        ORDER BY tl.line_no
                        """)
                .param("id", salesDocumentId)
                .query((rs, n) -> {
                    int quantity = rs.getInt("quantity");
                    int delivered = rs.getInt("delivered");
                    int closed = rs.getInt("closed_quantity");
                    return new DeliverySummary.DeliverySummaryLine(
                            new SalesLineRef(rs.getObject("id", UUID.class), rs.getInt("line_no")),
                            new ProductRef(
                                    rs.getObject("product_id", UUID.class),
                                    rs.getString("item_code"),
                                    rs.getString("product_name"),
                                    rs.getString("unit")),
                            quantity,
                            delivered,
                            closed,
                            Math.max(quantity - delivered - closed, 0));
                })
                .list());
    }

    private static void add(
            List<String> conditions, Map<String, Object> params, String sql, String name, Object value) {
        if (value != null) {
            conditions.add(sql);
            params.put(name, value);
        }
    }

    private static DeliveryView delivery(ResultSet rs, int n) throws SQLException {
        UUID documentId = rs.getObject("sales_document_id", UUID.class);
        UUID bundleId = rs.getObject("bundle_id", UUID.class);
        return new DeliveryView(
                rs.getObject("id", UUID.class),
                rs.getString("delivery_no"),
                new ProjectRef(
                        rs.getObject("project_id", UUID.class),
                        rs.getString("project_code"),
                        rs.getString("project_name")),
                documentId == null ? null : new SalesDocumentRef(documentId, rs.getString("document_no")),
                new PartnerRef(rs.getObject("customer_partner_id", UUID.class), rs.getString("partner_name")),
                rs.getObject("delivery_date", LocalDate.class),
                rs.getString("place"),
                DeliveryRoute.valueOf(rs.getString("route")),
                bundleId == null
                        ? null
                        : new BundleRef(bundleId, rs.getString("bundle_code"), rs.getString("bundle_name")),
                bundleId == null ? null : rs.getInt("bundle_set_quantity"),
                rs.getBoolean("component_shortage"),
                List.of(),
                DeliveryStatus.valueOf(rs.getString("status")),
                rs.getObject("transaction_id", UUID.class),
                rs.getString("note"),
                rs.getString("cancel_reason"),
                rs.getInt("version"),
                null,
                null);
    }

    private Map<UUID, List<DeliveryView.Line>> linesOf(Collection<UUID> deliveryIds) {
        // 마지막 쪽보다 뒤의 쪽은 비어 있다. 빈 목록으로는 IN ()을 만들 수 없다.
        if (deliveryIds.isEmpty()) {
            return Map.of();
        }
        return jdbc
                .sql("""
                        SELECT dl.delivery_id, dl.id, dl.line_no, dl.product_id, p.item_code, p.product_name, p.unit, dl.quantity,
                               dl.returned_quantity, dl.sales_line_id, sl.line_no AS sales_line_no,
                               dl.purchase_line_id, dl.loan_line_id, pl.line_no AS purchase_line_no, pl.document_id AS purchase_document_id,
                               pd.document_no AS purchase_document_no, dl.equipment_id, e.serial_no
                        FROM delivery.delivery_lines dl
                        JOIN product.products p ON p.id = dl.product_id
                        LEFT JOIN project.trade_lines sl ON sl.id = dl.sales_line_id
                        LEFT JOIN project.trade_lines pl ON pl.id = dl.purchase_line_id
                        LEFT JOIN project.trade_documents pd ON pd.id = pl.document_id
                        LEFT JOIN equipment.equipment e ON e.id = dl.equipment_id
                        WHERE dl.delivery_id IN (:ids)
                        ORDER BY dl.delivery_id, dl.line_no
                        """)
                .param("ids", deliveryIds)
                .query((rs, n) -> {
                    UUID salesLineId = rs.getObject("sales_line_id", UUID.class);
                    UUID purchaseLineId = rs.getObject("purchase_line_id", UUID.class);
                    UUID equipmentId = rs.getObject("equipment_id", UUID.class);
                    return Map.entry(
                            rs.getObject("delivery_id", UUID.class),
                            new DeliveryView.Line(
                                    rs.getObject("id", UUID.class),
                                    rs.getInt("line_no"),
                                    new ProductRef(
                                            rs.getObject("product_id", UUID.class),
                                            rs.getString("item_code"),
                                            rs.getString("product_name"),
                                            rs.getString("unit")),
                                    rs.getInt("quantity"),
                                    rs.getInt("returned_quantity"),
                                    salesLineId == null
                                            ? null
                                            : new SalesLineRef(salesLineId, rs.getInt("sales_line_no")),
                                    purchaseLineId == null
                                            ? null
                                            : new PurchaseLineRef(
                                                    purchaseLineId,
                                                    rs.getInt("purchase_line_no"),
                                                    rs.getObject("purchase_document_id", UUID.class),
                                                    rs.getString("purchase_document_no")),
                                    rs.getObject("loan_line_id", UUID.class),
                                    equipmentId == null
                                            ? null
                                            : new EquipmentRef(equipmentId, rs.getString("serial_no"))));
                })
                .list()
                .stream()
                .collect(Collectors.groupingBy(
                        Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    /** 구성 묶음 납품 때의 구성. 제품 Item Code 차례. */
    private Map<UUID, List<DeliveryView.Component>> bundleComponentsOf(Collection<UUID> deliveryIds) {
        if (deliveryIds.isEmpty()) {
            return Map.of();
        }
        return jdbc
                .sql("""
                        SELECT c.delivery_id, c.product_id, p.item_code, p.product_name, p.unit, c.quantity_per_set
                        FROM delivery.delivery_bundle_components c
                        JOIN product.products p ON p.id = c.product_id
                        WHERE c.delivery_id IN (:ids)
                        ORDER BY c.delivery_id, p.item_code
                        """)
                .param("ids", deliveryIds)
                .query((rs, n) -> Map.entry(
                        rs.getObject("delivery_id", UUID.class),
                        new DeliveryView.Component(
                                new ProductRef(
                                        rs.getObject("product_id", UUID.class),
                                        rs.getString("item_code"),
                                        rs.getString("product_name"),
                                        rs.getString("unit")),
                                rs.getInt("quantity_per_set"))))
                .list()
                .stream()
                .collect(Collectors.groupingBy(
                        Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    private List<DeliveryView.Return> returns(UUID deliveryId) {
        return jdbc.sql("""
                        SELECT r.delivery_line_id, r.quantity, r.return_date, r.reason, r.transaction_id
                        FROM delivery.delivery_returns r
                        JOIN delivery.delivery_lines dl ON dl.id = r.delivery_line_id
                        WHERE dl.delivery_id = :id AND r.cancelled_at IS NULL
                        ORDER BY r.return_date, r.created_at, r.id
                        """)
                .param("id", deliveryId)
                .query((rs, n) -> new DeliveryView.Return(
                        rs.getObject("delivery_line_id", UUID.class),
                        rs.getInt("quantity"),
                        rs.getObject("return_date", LocalDate.class),
                        rs.getString("reason"),
                        rs.getObject("transaction_id", UUID.class)))
                .list();
    }
}
