package kr.co.unipoint.asset.delivery.infrastructure.persistence;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.delivery.application.DeliveryQueries;
import kr.co.unipoint.asset.delivery.application.DeliveryView;
import kr.co.unipoint.asset.delivery.application.DeliveryView.EquipmentRef;
import kr.co.unipoint.asset.delivery.application.DeliveryView.PartnerRef;
import kr.co.unipoint.asset.delivery.application.DeliveryView.ProductRef;
import kr.co.unipoint.asset.delivery.application.DeliveryView.ProjectRef;
import kr.co.unipoint.asset.delivery.application.DeliveryView.SalesDocumentRef;
import kr.co.unipoint.asset.delivery.application.DeliveryView.SalesLineRef;
import kr.co.unipoint.asset.delivery.domain.DeliveryRoute;
import kr.co.unipoint.asset.delivery.domain.DeliveryStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** {@link DeliveryQueries}의 JdbcClient 구현. 프로젝트·문서·거래처·제품·장비는 아래 모듈 테이블을 JOIN해 이름을 붙인다. */
@Component
class JdbcDeliveryQueries implements DeliveryQueries {

    private final JdbcClient jdbc;

    JdbcDeliveryQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<DeliveryView> find(UUID id) {
        return jdbc.sql("""
                        SELECT d.id, d.delivery_no, d.project_id, pj.project_code, pj.project_name,
                               d.sales_document_id, td.document_no, d.customer_partner_id, cp.partner_name,
                               d.delivery_date, d.place, d.route, d.status, d.transaction_id, d.note
                        FROM delivery.deliveries d
                        JOIN project.projects pj ON pj.id = d.project_id
                        LEFT JOIN project.trade_documents td ON td.id = d.sales_document_id
                        JOIN partner.partners cp ON cp.id = d.customer_partner_id
                        WHERE d.id = :id
                        """)
                .param("id", id)
                .query((rs, n) -> {
                    UUID documentId = rs.getObject("sales_document_id", UUID.class);
                    return new DeliveryView(
                            rs.getObject("id", UUID.class),
                            rs.getString("delivery_no"),
                            new ProjectRef(
                                    rs.getObject("project_id", UUID.class),
                                    rs.getString("project_code"),
                                    rs.getString("project_name")),
                            documentId == null ? null : new SalesDocumentRef(documentId, rs.getString("document_no")),
                            new PartnerRef(
                                    rs.getObject("customer_partner_id", UUID.class), rs.getString("partner_name")),
                            rs.getObject("delivery_date", LocalDate.class),
                            rs.getString("place"),
                            DeliveryRoute.valueOf(rs.getString("route")),
                            DeliveryStatus.valueOf(rs.getString("status")),
                            rs.getObject("transaction_id", UUID.class),
                            rs.getString("note"),
                            null);
                })
                .optional()
                .map(d -> d.withLines(lines(d.id())));
    }

    private List<DeliveryView.Line> lines(UUID deliveryId) {
        return jdbc.sql("""
                        SELECT dl.id, dl.line_no, dl.product_id, p.item_code, p.product_name, dl.quantity,
                               dl.returned_quantity, dl.sales_line_id, tl.line_no AS sales_line_no,
                               dl.equipment_id, e.serial_no
                        FROM delivery.delivery_lines dl
                        JOIN product.products p ON p.id = dl.product_id
                        LEFT JOIN project.trade_lines tl ON tl.id = dl.sales_line_id
                        LEFT JOIN equipment.equipment e ON e.id = dl.equipment_id
                        WHERE dl.delivery_id = :id
                        ORDER BY dl.line_no
                        """)
                .param("id", deliveryId)
                .query((rs, n) -> {
                    UUID salesLineId = rs.getObject("sales_line_id", UUID.class);
                    UUID equipmentId = rs.getObject("equipment_id", UUID.class);
                    return new DeliveryView.Line(
                            rs.getObject("id", UUID.class),
                            rs.getInt("line_no"),
                            new ProductRef(
                                    rs.getObject("product_id", UUID.class),
                                    rs.getString("item_code"),
                                    rs.getString("product_name")),
                            rs.getInt("quantity"),
                            rs.getInt("returned_quantity"),
                            salesLineId == null ? null : new SalesLineRef(salesLineId, rs.getInt("sales_line_no")),
                            equipmentId == null ? null : new EquipmentRef(equipmentId, rs.getString("serial_no")));
                })
                .list();
    }
}
