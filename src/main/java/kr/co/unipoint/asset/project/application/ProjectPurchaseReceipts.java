package kr.co.unipoint.asset.project.application;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.project.api.PurchaseReceipts;
import kr.co.unipoint.asset.project.domain.TradeDocument;
import kr.co.unipoint.asset.project.domain.TradeDocumentRepository;
import kr.co.unipoint.asset.project.domain.TradeLine;
import kr.co.unipoint.asset.project.domain.TradeRoute;
import org.springframework.stereotype.Component;

/** {@link PurchaseReceipts} 구현. */
@Component
class ProjectPurchaseReceipts implements PurchaseReceipts {

    private final TradeDocumentRepository documents;

    ProjectPurchaseReceipts(TradeDocumentRepository documents) {
        this.documents = documents;
    }

    @Override
    public Optional<ReceiptDocument> lockForReceipt(UUID documentId) {
        return documents
                .findForUpdate(documentId)
                .map(d -> new ReceiptDocument(
                        d.id(),
                        d.projectId(),
                        d.tradeType().name(),
                        d.status().name(),
                        d.partnerId(),
                        d.lines().stream()
                                .map(line -> new ReceiptLine(
                                        line.id(),
                                        line.lineNo(),
                                        line.productId(),
                                        line.route() == TradeRoute.DIRECT,
                                        line.remainingQuantity(),
                                        line.closed()))
                                .toList()));
    }

    @Override
    public void recordReceipt(UUID documentId, List<LineReceipt> receipts, UUID actorId) {
        TradeDocument document = documents
                .findForUpdate(documentId)
                .orElseThrow(() -> new IllegalStateException("잠근 문서가 없습니다: " + documentId));
        Map<UUID, TradeLine> lineById =
                document.lines().stream().collect(Collectors.toMap(TradeLine::id, Function.identity()));
        for (LineReceipt receipt : receipts) {
            document.receive(lineById.get(receipt.tradeLineId()), receipt.quantity(), receipt.closeReason(), actorId);
        }
        document.completeIfDone(actorId);
        documents.saveAndFlush(document);
    }
}
