package kr.co.unipoint.asset.project.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.project.domain.DuplicateDocument;
import kr.co.unipoint.asset.project.domain.TradeDocument;
import kr.co.unipoint.asset.project.domain.TradeDocumentRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/** {@link TradeDocumentRepository}의 Spring Data 구현. 겹침·존재 검사는 삭제된 문서도 보도록 native SQL로 한다. */
interface JpaTradeDocumentRepository extends JpaRepository<TradeDocument, UUID>, TradeDocumentRepository {

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM TradeDocument d WHERE d.id = :id")
    Optional<TradeDocument> findForUpdate(UUID id);

    @Override
    @Query(
            value = "SELECT coalesce(max(line_no), 0) FROM project.trade_lines WHERE document_id = :documentId",
            nativeQuery = true)
    int maxLineNo(UUID documentId);

    @Override
    default Optional<DuplicateDocument> findDuplicate(UUID partnerId, String documentNo, UUID exceptId) {
        return findDuplicateRow(partnerId, documentNo, exceptId)
                .map(row -> new DuplicateDocument(row.getId(), row.getDocumentNo(), row.getStatus(), row.getDeleted()));
    }

    @Query(value = """
                    SELECT id, document_no AS documentNo, status, deleted_at IS NOT NULL AS deleted
                    FROM project.trade_documents
                    WHERE partner_id = :partnerId AND document_no = :documentNo
                      AND (CAST(:exceptId AS uuid) IS NULL OR id <> :exceptId)
                    LIMIT 1
                    """, nativeQuery = true)
    Optional<DuplicateRow> findDuplicateRow(UUID partnerId, String documentNo, UUID exceptId);

    interface DuplicateRow {
        UUID getId();

        String getDocumentNo();

        String getStatus();

        boolean getDeleted();
    }

    @Override
    @Query(value = """
                    SELECT EXISTS (SELECT 1 FROM project.trade_documents
                                   WHERE project_id = :projectId AND deleted_at IS NULL AND status IN (:statuses))
                    """, nativeQuery = true)
    boolean existsInProject(UUID projectId, Collection<String> statuses);

    @Override
    @Query(
            value = "SELECT EXISTS (SELECT 1 FROM project.trade_documents WHERE project_id = :projectId)",
            nativeQuery = true)
    boolean existsAnyInProject(UUID projectId);
}
