package kr.co.unipoint.asset.project.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.project.domain.CopySourceLine;
import kr.co.unipoint.asset.project.domain.DeletedDocument;
import kr.co.unipoint.asset.project.domain.DuplicateDocument;
import kr.co.unipoint.asset.project.domain.TradeDocument;
import kr.co.unipoint.asset.project.domain.TradeDocumentRepository;
import kr.co.unipoint.asset.project.domain.TradeDocumentStatus;
import kr.co.unipoint.asset.project.domain.TradeRoute;
import kr.co.unipoint.asset.project.domain.TradeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/** {@link TradeDocumentRepository}의 Spring Data 구현. 겹침·존재 검사는 삭제된 문서도 보도록 native SQL로 한다. */
interface JpaTradeDocumentRepository extends JpaRepository<TradeDocument, UUID>, TradeDocumentRepository {

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM TradeDocument d WHERE d.id = :id")
    Optional<TradeDocument> findForUpdate(UUID id);

    @Override
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("SELECT d FROM TradeDocument d WHERE d.id = :id")
    Optional<TradeDocument> findForShare(UUID id);

    @Override
    @Query(
            value = "SELECT document_id FROM project.trade_lines WHERE id = :lineId AND deleted_at IS NULL",
            nativeQuery = true)
    Optional<UUID> findDocumentIdByLine(UUID lineId);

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

    @Override
    default Optional<DeletedDocument> lockDeleted(UUID id) {
        return lockDeletedRow(id).map(row -> new DeletedDocument(row.getProjectId(), row.getVersion()));
    }

    @Query(value = """
                    SELECT project_id AS projectId, version
                    FROM project.trade_documents
                    WHERE id = :id AND deleted_at IS NOT NULL
                    FOR UPDATE
                    """, nativeQuery = true)
    Optional<DeletedRow> lockDeletedRow(UUID id);

    interface DeletedRow {
        UUID getProjectId();

        int getVersion();
    }

    @Override
    @Modifying
    @Query(value = """
                    UPDATE project.trade_documents
                    SET deleted_at = NULL, deleted_by = NULL, updated_at = now(), updated_by = :actorId,
                        version = version + 1
                    WHERE id = :id AND deleted_at IS NOT NULL
                    """, nativeQuery = true)
    void restore(UUID id, UUID actorId);

    @Override
    default List<CopySourceLine> findCopySources(Collection<UUID> lineIds) {
        return findCopySourceRows(lineIds).stream()
                .map(row -> new CopySourceLine(
                        row.getId(),
                        row.getDocumentId(),
                        row.getProjectId(),
                        TradeType.valueOf(row.getTradeType()),
                        TradeDocumentStatus.valueOf(row.getStatus()),
                        row.getProductId(),
                        row.getQuantity(),
                        TradeRoute.valueOf(row.getRoute())))
                .toList();
    }

    @Query(value = """
                    SELECT l.id, l.document_id AS documentId, d.project_id AS projectId, d.trade_type AS tradeType,
                           d.status, l.product_id AS productId, l.quantity - l.closed_quantity AS quantity, l.route
                    FROM project.trade_lines l
                    JOIN project.trade_documents d ON d.id = l.document_id
                    WHERE l.id IN (:lineIds) AND l.deleted_at IS NULL AND d.deleted_at IS NULL
                    """, nativeQuery = true)
    List<CopySourceRow> findCopySourceRows(Collection<UUID> lineIds);

    interface CopySourceRow {
        UUID getId();

        UUID getDocumentId();

        UUID getProjectId();

        String getTradeType();

        String getStatus();

        UUID getProductId();

        int getQuantity();

        String getRoute();
    }
}
