package kr.co.unipoint.asset.project.infrastructure.persistence;

import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.PurchaseReferences;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** {@link PurchaseReferences} 구현. 지워지지 않은 매입·선발주 문서만 참조할 수 있다. */
@Component
class JdbcPurchaseReferences implements PurchaseReferences {

    private final JdbcClient jdbc;

    JdbcPurchaseReferences(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean lockPurchase(UUID tradeDocumentId) {
        return jdbc.sql("""
                        SELECT id FROM project.trade_documents
                        WHERE id = :id AND deleted_at IS NULL AND trade_type IN ('PURCHASE', 'PRE_ORDER')
                        FOR SHARE
                        """)
                .param("id", tradeDocumentId)
                .query(UUID.class)
                .optional()
                .isPresent();
    }
}
