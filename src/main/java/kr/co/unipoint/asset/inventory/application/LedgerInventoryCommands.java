package kr.co.unipoint.asset.inventory.application;

import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.InventoryCommands;
import org.springframework.stereotype.Component;

/** {@link InventoryCommands} 구현. 처리마다 따로 둔 클래스에 넘긴다. */
@Component
class LedgerInventoryCommands implements InventoryCommands {

    private final InventoryReceipts receipts;
    private final InventoryIssues issues;

    LedgerInventoryCommands(InventoryReceipts receipts, InventoryIssues issues) {
        this.receipts = receipts;
        this.issues = issues;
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
