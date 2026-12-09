package kr.co.unipoint.asset.loan.infrastructure.persistence;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.product.api.ProductOpenUsage;
import kr.co.unipoint.asset.product.api.ProductUsage;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 삭제되지 않은 대차 문서의 빼지 않은 품목이 가리키는 제품은 이력이 있다(INV-79). 사용 중지를 막는 남은 양 중 진행 중 대차의 잔량을 맡는다(INV-71). {@code
 * ix_loan_lines_product_id}로 찾는다.
 */
@Component
class JdbcLoanProductUsage implements ProductUsage {

    private final JdbcClient jdbc;

    JdbcLoanProductUsage(JdbcClient jdbc) {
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
                        FROM loan.loan_lines l
                        JOIN loan.loan_documents d ON d.id = l.loan_id
                        WHERE l.product_id IN (:ids) AND l.deleted_at IS NULL AND d.deleted_at IS NULL
                        """).param("ids", productIds).query(UUID.class).list());
    }

    @Override
    public ProductOpenUsage openUsage(UUID productId) {
        long remaining = jdbc.sql("""
                        SELECT coalesce(sum(l.quantity - l.settled_quantity), 0)
                        FROM loan.loan_lines l
                        JOIN loan.loan_documents d ON d.id = l.loan_id
                        WHERE l.product_id = :id AND l.deleted_at IS NULL AND d.deleted_at IS NULL
                          AND d.status = 'OPEN'
                        """).param("id", productId).query(Long.class).single();
        return new ProductOpenUsage(0, 0, 0, remaining);
    }
}
