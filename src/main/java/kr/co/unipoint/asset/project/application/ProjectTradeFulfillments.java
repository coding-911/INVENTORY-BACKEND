package kr.co.unipoint.asset.project.application;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.project.api.TradeFulfillments;
import kr.co.unipoint.asset.project.domain.TradeDocument;
import kr.co.unipoint.asset.project.domain.TradeDocumentRepository;
import kr.co.unipoint.asset.project.domain.TradeLine;
import kr.co.unipoint.asset.project.domain.TradeRoute;
import org.springframework.stereotype.Component;

/** {@link TradeFulfillments} 구현. */
@Component
class ProjectTradeFulfillments implements TradeFulfillments {

    private final TradeDocumentRepository documents;

    ProjectTradeFulfillments(TradeDocumentRepository documents) {
        this.documents = documents;
    }

    @Override
    public Optional<FulfillmentDocument> lock(UUID documentId) {
        return documents
                .findForUpdate(documentId)
                .map(d -> new FulfillmentDocument(
                        d.id(),
                        d.projectId(),
                        d.tradeType().name(),
                        d.status().name(),
                        d.partnerId(),
                        d.lines().stream()
                                .map(line -> new FulfillmentLine(
                                        line.id(),
                                        line.lineNo(),
                                        line.productId(),
                                        line.route() == TradeRoute.DIRECT,
                                        line.fulfilledQuantity(),
                                        line.remainingQuantity(),
                                        line.closed()))
                                .toList()));
    }

    @Override
    public void record(UUID documentId, List<LineFulfillment> fulfillments, UUID actorId) {
        TradeDocument document = documents
                .findForUpdate(documentId)
                .orElseThrow(() -> new IllegalStateException("잠근 문서가 없습니다: " + documentId));
        Map<UUID, TradeLine> lineById =
                document.lines().stream().collect(Collectors.toMap(TradeLine::id, Function.identity()));
        for (LineFulfillment f : fulfillments) {
            document.fulfill(lineById.get(f.tradeLineId()), f.quantity(), f.closeReason(), actorId);
        }
        document.completeIfDone(actorId);
        documents.saveAndFlush(document);
    }

    @Override
    public void revert(UUID documentId, List<LineFulfillment> fulfillments, UUID actorId) {
        TradeDocument document = documents
                .findForUpdate(documentId)
                .orElseThrow(() -> new IllegalStateException("잠근 문서가 없습니다: " + documentId));
        Map<UUID, TradeLine> lineById =
                document.lines().stream().collect(Collectors.toMap(TradeLine::id, Function.identity()));
        for (LineFulfillment f : fulfillments) {
            document.revert(lineById.get(f.tradeLineId()), f.quantity(), actorId);
        }
        document.reopenIfRemaining(actorId);
        documents.saveAndFlush(document);
    }
}
