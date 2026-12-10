package kr.co.unipoint.asset.loan.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.loan.domain.DeletedLoan;
import kr.co.unipoint.asset.loan.domain.LoanDocument;
import kr.co.unipoint.asset.loan.domain.LoanDocumentRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/** {@link LoanDocumentRepository}의 Spring Data 구현. 삭제된 문서를 보는 것은 native SQL로 한다. */
interface JpaLoanDocumentRepository extends JpaRepository<LoanDocument, UUID>, LoanDocumentRepository {

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM LoanDocument d WHERE d.id = :id")
    Optional<LoanDocument> findForUpdate(UUID id);

    @Override
    @Query(value = "SELECT DISTINCT loan_id FROM loan.loan_lines WHERE id IN (:lineIds)", nativeQuery = true)
    List<UUID> findIdsByLines(Collection<UUID> lineIds);

    @Override
    @Query(value = "SELECT nextval('loan.sq_loan_documents_no')", nativeQuery = true)
    long nextNumber();

    @Override
    @Query(value = "SELECT coalesce(max(line_no), 0) FROM loan.loan_lines WHERE loan_id = :loanId", nativeQuery = true)
    int maxLineNo(UUID loanId);

    @Override
    default Optional<DeletedLoan> lockDeleted(UUID id) {
        return lockDeletedVersion(id).map(DeletedLoan::new);
    }

    @Query(
            value = "SELECT version FROM loan.loan_documents WHERE id = :id AND deleted_at IS NOT NULL FOR UPDATE",
            nativeQuery = true)
    Optional<Integer> lockDeletedVersion(UUID id);

    @Override
    @Modifying
    @Query(value = """
                    UPDATE loan.loan_documents
                    SET deleted_at = NULL, deleted_by = NULL, updated_at = now(), updated_by = :actorId,
                        version = version + 1
                    WHERE id = :id AND deleted_at IS NOT NULL
                    """, nativeQuery = true)
    void restore(UUID id, UUID actorId);
}
