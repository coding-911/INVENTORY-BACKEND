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
    private final ReversalService reversals;

    LedgerInventoryCommands(InventoryReceipts receipts, InventoryIssues issues, ReversalService reversals) {
        this.receipts = receipts;
        this.issues = issues;
        this.reversals = reversals;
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
        return issues.issue(issue, requestId, canCorrectRecords, actorId);
    }
}
