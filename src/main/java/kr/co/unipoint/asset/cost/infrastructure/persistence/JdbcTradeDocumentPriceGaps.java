package kr.co.unipoint.asset.cost.infrastructure.persistence;

import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.project.api.TradeDocumentPriceGaps;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@link TradeDocumentPriceGaps}의 JdbcClient 구현. 거래 문서·품목은 아래 모듈 테이블을 읽는다(조회 JOIN, directory-structure 5절). */
@Repository
class JdbcTradeDocumentPriceGaps implements TradeDocumentPriceGaps {

    private final JdbcClient jdbc;

    JdbcTradeDocumentPriceGaps(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<UUID> documentsMissingPrice() {
        return jdbc.sql("""
                        SELECT d.id
                        FROM project.trade_documents d
                        WHERE d.deleted_at IS NULL AND d.status <> 'CANCELLED'
                          AND EXISTS (SELECT 1 FROM project.trade_lines l
                                      WHERE l.document_id = d.id AND l.deleted_at IS NULL
                                        AND NOT EXISTS (SELECT 1 FROM cost.line_prices p WHERE p.trade_line_id = l.id))
                        """).query(UUID.class).list();
    }
}
