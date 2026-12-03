package kr.co.unipoint.asset.project.infrastructure.persistence;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.product.api.ProductOpenUsage;
import kr.co.unipoint.asset.product.api.ProductUsage;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 삭제되지 않은 거래 문서의 빼지 않은 품목이 가리키는 제품은 이력이 있다(INV-79). 사용 중지를 막는 남은 양 중 작성 중·확정 문서의 품목 수를 맡는다(INV-71).
 * {@code ix_trade_lines_product_id}로 찾는다.
 */
@Component
class JdbcProjectProductUsage implements ProductUsage {

    private final JdbcClient jdbc;

    JdbcProjectProductUsage(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Set<UUID> withHistory(Collection<UUID> productIds) {
        if (productIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(
                jdbc.sql("""
                        SELECT DISTINCT l.product_id
                        FROM project.trade_lines l
                        JOIN project.trade_documents d ON d.id = l.document_id
                        WHERE l.product_id IN (:ids) AND l.deleted_at IS NULL AND d.deleted_at IS NULL
                        """).param("ids", productIds).query(UUID.class).list());
    }

    @Override
    public ProductOpenUsage openUsage(UUID productId) {
        long lines = jdbc.sql("""
                        SELECT count(*)
                        FROM project.trade_lines l
                        JOIN project.trade_documents d ON d.id = l.document_id
                        WHERE l.product_id = :id AND l.deleted_at IS NULL AND d.deleted_at IS NULL
                          AND d.status IN ('DRAFT', 'CONFIRMED')
                        """).param("id", productId).query(Long.class).single();
        return new ProductOpenUsage(0, lines, 0, 0);
    }
}
