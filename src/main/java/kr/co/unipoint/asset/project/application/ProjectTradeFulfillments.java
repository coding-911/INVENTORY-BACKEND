package kr.co.unipoint.asset.project.application;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.project.api.TradeFulfillments;
import kr.co.unipoint.asset.project.api.TradeLineAllocations;
import kr.co.unipoint.asset.project.domain.TradeDocument;
import kr.co.unipoint.asset.project.domain.TradeDocumentChange;
import kr.co.unipoint.asset.project.domain.TradeDocumentChangeRepository;
import kr.co.unipoint.asset.project.domain.TradeDocumentRepository;
import kr.co.unipoint.asset.project.domain.TradeLine;
import kr.co.unipoint.asset.project.domain.TradeRoute;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/** {@link TradeFulfillments} 구현. */
@Component
class ProjectTradeFulfillments implements TradeFulfillments {

    private final TradeDocumentRepository documents;
    private final TradeDocumentChangeRepository changes;
    private final ObjectProvider<TradeLineAllocations> allocations;

    ProjectTradeFulfillments(
            TradeDocumentRepository documents,
            TradeDocumentChangeRepository changes,
            ObjectProvider<TradeLineAllocations> allocations) {
        this.documents = documents;
        this.changes = changes;
        this.allocations = allocations;
    }

    @Override
    public Optional<FulfillmentDocument> lock(UUID documentId) {
        return documents.findForUpdate(documentId).map(ProjectTradeFulfillments::fulfillment);
    }

    @Override
    public Optional<FulfillmentDocument> lockByLine(UUID tradeLineId) {
        return documents.findDocumentIdByLine(tradeLineId).flatMap(this::lock);
    }

    @Override
    public List<FulfillmentDocument> lockByLines(Collection<UUID> tradeLineIds) {
        return tradeLineIds.stream()
                .distinct()
                .map(documents::findDocumentIdByLine)
                .flatMap(Optional::stream)
                .distinct()
                .sorted()
                .map(this::lock)
                .flatMap(Optional::stream)
                .toList();
    }

    private static FulfillmentDocument fulfillment(TradeDocument d) {
        return new FulfillmentDocument(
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
                                line.quantity(),
                                line.route() == TradeRoute.DIRECT,
                                line.fulfilledQuantity(),
                                line.remainingQuantity(),
                                line.closed()))
                        .toList());
    }

    @Override
    public void record(UUID documentId, List<LineFulfillment> fulfillments, UUID transactionId, UUID actorId) {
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
        // 입고 중 잔량 마감도 발주 예정 배정을 푼다(#88).
        fulfillments.stream()
                .filter(f -> f.closeReason() != null)
                .forEach(f ->
                        allocations.ifAvailable(a -> a.releaseForClosedLine(f.tradeLineId(), transactionId, actorId)));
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

    @Override
    public void refund(UUID documentId, List<LineFulfillment> refunds, String reason, UUID actorId) {
        changeRefunded(documentId, refunds, -1, reason, actorId);
    }

    @Override
    public void unrefund(UUID documentId, List<LineFulfillment> refunds, String reason, UUID actorId) {
        changeRefunded(documentId, refunds, 1, reason, actorId);
    }

    /** 환불(−)·환불 취소(+): 품목 수량과 처리 수량을 같이 바꾸고 수량 변경을 이력에 남긴다. */
    private void changeRefunded(UUID documentId, List<LineFulfillment> refunds, int sign, String reason, UUID actorId) {
        TradeDocument document = documents
                .findForUpdate(documentId)
                .orElseThrow(() -> new IllegalStateException("잠근 문서가 없습니다: " + documentId));
        Map<UUID, TradeLine> lineById =
                document.lines().stream().collect(Collectors.toMap(TradeLine::id, Function.identity()));
        List<TradeDocumentChange> recorded = new ArrayList<>();
        for (LineFulfillment refund : refunds) {
            TradeLine line = lineById.get(refund.tradeLineId());
            int before = line.quantity();
            document.changeRefunded(line, sign * refund.quantity(), actorId);
            recorded.add(TradeDocumentChange.of(
                    documentId, line.id(), "quantity", before, line.quantity(), reason, actorId));
        }
        documents.saveAndFlush(document);
        changes.saveAll(recorded);
    }
}
