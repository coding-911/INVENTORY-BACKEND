package kr.co.unipoint.asset.inventory.application;

import java.util.UUID;
import java.util.function.Function;
import kr.co.unipoint.asset.inventory.api.InventoryCommands;
import kr.co.unipoint.asset.inventory.domain.TransactionType;
import org.springframework.stereotype.Component;

/** {@link InventoryCommands} 구현. 처리마다 따로 둔 클래스에 넘긴다. */
@Component
class LedgerInventoryCommands implements InventoryCommands {

    private final InventoryReceipts receipts;
    private final InventoryIssues issues;
    private final InventoryReturns returns;
    private final ReversalService reversals;
    private final InventoryLoans loans;

    LedgerInventoryCommands(
            InventoryReceipts receipts,
            InventoryIssues issues,
            InventoryReturns returns,
            ReversalService reversals,
            InventoryLoans loans) {
        this.receipts = receipts;
        this.issues = issues;
        this.returns = returns;
        this.reversals = reversals;
        this.loans = loans;
    }

    @Override
    public UUID loanReceive(LoanReceipt receipt, String requestId, boolean canCorrectRecords, UUID actorId) {
        return loans.receive(receipt, requestId, canCorrectRecords, actorId);
    }

    @Override
    public UUID loanIssue(LoanIssue issue, String requestId, boolean canCorrectRecords, UUID actorId) {
        return loans.issue(issue, requestId, canCorrectRecords, actorId);
    }

    @Override
    public UUID tempInstall(TempInstall install, String requestId, boolean canCorrectRecords, UUID actorId) {
        return loans.tempInstall(install, requestId, canCorrectRecords, actorId);
    }

    @Override
    public UUID loanSettle(LoanSettlement settlement, String requestId, boolean canCorrectRecords, UUID actorId) {
        return loans.settle(settlement, requestId, canCorrectRecords, actorId);
    }

    @Override
    public UUID customerReturn(
            CustomerReturn customerReturn, String requestId, boolean canCorrectRecords, UUID actorId) {
        return returns.customerReturn(customerReturn, requestId, canCorrectRecords, actorId);
    }

    @Override
    public UUID exchange(Exchange exchange, String requestId, boolean canCorrectRecords, UUID actorId) {
        return returns.exchange(exchange, requestId, canCorrectRecords, actorId);
    }

    @Override
    public UUID supplierReturn(
            SupplierReturn supplierReturn, String requestId, boolean canCorrectRecords, UUID actorId) {
        return returns.supplierReturn(supplierReturn, requestId, canCorrectRecords, actorId);
    }

    @Override
    public Corrected correct(
            UUID transactionId,
            String transactionType,
            String reason,
            String requestId,
            boolean canCorrectRecords,
            boolean canAdjust,
            UUID actorId,
            Function<Correction, UUID> redo) {
        return reversals.correct(
                transactionId,
                TransactionType.valueOf(transactionType),
                reason,
                requestId,
                canCorrectRecords,
                canAdjust,
                actorId,
                redo);
    }

    @Override
    public UUID receive(Receipt receipt, String requestId, boolean canCorrectRecords, UUID actorId) {
        return receipts.receive(receipt, requestId, canCorrectRecords, actorId);
    }

    @Override
    public UUID issue(Issue issue, String requestId, boolean canCorrectRecords, UUID actorId) {
        return issues.issue(issue, requestId, canCorrectRecords, actorId, false);
    }

    @Override
    public UUID issueFromSite(Issue issue, String requestId, boolean canCorrectRecords, UUID actorId) {
        return issues.issue(issue, requestId, canCorrectRecords, actorId, true);
    }
}
