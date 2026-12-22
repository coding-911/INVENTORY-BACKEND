package kr.co.unipoint.asset.loan.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.loan.domain.LoanSettlement;
import kr.co.unipoint.asset.loan.domain.LoanSettlementRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/** {@link LoanSettlementRepository}의 Spring Data 구현. */
interface JpaLoanSettlementRepository extends JpaRepository<LoanSettlement, UUID>, LoanSettlementRepository {

    @Override
    @Query("""
            SELECT s FROM LoanSettlement s
            WHERE s.transactionId = :transactionId
              AND s.status = kr.co.unipoint.asset.loan.domain.SettlementStatus.POSTED
            ORDER BY s.id
            """)
    List<LoanSettlement> findPostedByTransaction(UUID transactionId);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT s FROM LoanSettlement s
            WHERE s.transactionId = :transactionId
              AND s.status = kr.co.unipoint.asset.loan.domain.SettlementStatus.POSTED
            ORDER BY s.id
            """)
    List<LoanSettlement> lockPostedByTransaction(UUID transactionId);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT s FROM LoanSettlement s
            WHERE s.loanLineId IN :loanLineIds
              AND s.status = kr.co.unipoint.asset.loan.domain.SettlementStatus.PENDING_APPROVAL
            ORDER BY s.id
            """)
    List<LoanSettlement> lockPendingByLines(Collection<UUID> loanLineIds);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM LoanSettlement s WHERE s.id = :id")
    Optional<LoanSettlement> lockById(UUID id);

    @Override
    @Query(value = """
                    SELECT EXISTS (SELECT 1 FROM loan.loan_documents
                                   WHERE converted_trade_document_id = :tradeDocumentId AND id <> :loanId)
                    """, nativeQuery = true)
    boolean convertedByOther(UUID tradeDocumentId, UUID loanId);

    @Override
    @Query(value = """
                    SELECT count(*) FROM loan.loan_settlements s JOIN loan.loan_lines l ON l.id = s.loan_line_id
                    WHERE l.loan_id = :loanId AND s.status = 'POSTED' AND s.trade_document_id IS NOT NULL
                    """, nativeQuery = true)
    long countPostedConversions(UUID loanId);

    @Override
    @Query(
            value = "SELECT DISTINCT loan_id FROM loan.loan_lines WHERE id IN (:loanLineIds) ORDER BY loan_id",
            nativeQuery = true)
    List<UUID> loanIdsOfLines(Collection<UUID> loanLineIds);
}
