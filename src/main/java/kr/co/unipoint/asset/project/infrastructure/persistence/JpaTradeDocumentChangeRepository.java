package kr.co.unipoint.asset.project.infrastructure.persistence;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.project.domain.TradeDocumentChange;
import kr.co.unipoint.asset.project.domain.TradeDocumentChangeRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/** {@link TradeDocumentChangeRepository}의 Spring Data 구현. */
interface JpaTradeDocumentChangeRepository
        extends JpaRepository<TradeDocumentChange, UUID>, TradeDocumentChangeRepository {

    @Override
    default Set<UUID> linesWithHistory(Collection<UUID> lineIds) {
        return lineIds.isEmpty() ? Set.of() : new HashSet<>(findLinesWithHistory(lineIds));
    }

    @Query(
            value = "SELECT DISTINCT line_id FROM project.trade_document_changes WHERE line_id IN (:lineIds)",
            nativeQuery = true)
    List<UUID> findLinesWithHistory(Collection<UUID> lineIds);
}
