package kr.co.unipoint.asset.delivery.application;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.PurchaseAdjustments;
import kr.co.unipoint.asset.project.api.TradeFulfillments;
import kr.co.unipoint.asset.project.api.TradeFulfillments.FulfillmentDocument;
import kr.co.unipoint.asset.project.api.TradeFulfillments.FulfillmentLine;
import kr.co.unipoint.asset.project.api.TradeFulfillments.LineFulfillment;
import org.springframework.stereotype.Component;

/** {@link PurchaseAdjustments} 구현. 발주 입고와 같이 {@link TradeFulfillments}로 처리 수량을 바꾼다. 품목이 여러 줄이면 합쳐서 본다. */
@Component
class DeliveryPurchaseAdjustments implements PurchaseAdjustments {

    private static final List<String> EXCESS_OPTIONS = List.of("INCREASE_ORDER", "UNPLANNED_RECEIPT");

    private final TradeFulfillments documents;

    DeliveryPurchaseAdjustments(TradeFulfillments documents) {
        this.documents = documents;
    }

    @Override
    public void adjust(UUID documentId, List<AdjustedLine> lines, UUID actorId) {
        FulfillmentDocument document = documents
                .lock(documentId)
                .filter(d -> !"SALES".equals(d.tradeType()))
                .orElseThrow(() ->
                        BusinessException.invalidField("sourceTransactionId", "NO_PURCHASE", "원래 입고의 발주가 없거나 지워졌습니다"));
        Map<UUID, FulfillmentLine> lineById =
                document.lines().stream().collect(Collectors.toMap(FulfillmentLine::id, Function.identity()));
        Map<UUID, Integer> net = new LinkedHashMap<>();
        Map<UUID, Integer> firstIndex = new LinkedHashMap<>();
        for (AdjustedLine line : lines) {
            if (!lineById.containsKey(line.tradeLineId())) {
                throw BusinessException.invalidField(
                        "lines[" + line.index() + "].tradeLineId", "NOT_FOUND", "원래 입고의 발주 품목이 아닙니다");
            }
            net.merge(line.tradeLineId(), line.quantityDelta(), Integer::sum);
            firstIndex.putIfAbsent(line.tradeLineId(), line.index());
        }
        List<LineFulfillment> added = new ArrayList<>();
        List<LineFulfillment> removed = new ArrayList<>();
        for (Map.Entry<UUID, Integer> e : net.entrySet()) {
            FulfillmentLine tradeLine = lineById.get(e.getKey());
            int delta = e.getValue();
            if (delta > tradeLine.remaining()) {
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("tradeLineId", tradeLine.id());
                details.put("lineNo", tradeLine.lineNo());
                details.put("remaining", tradeLine.remaining());
                details.put("requested", delta);
                details.put("options", EXCESS_OPTIONS);
                throw new BusinessException(ErrorCode.RECEIPT_EXCEEDS_REMAINING, null, "INV-64", details);
            }
            if (-delta > tradeLine.fulfilled()) {
                throw BusinessException.invalidField(
                        "lines[" + firstIndex.get(tradeLine.id()) + "].quantityDelta",
                        "EXCEEDS_FULFILLED",
                        "발주 품목의 처리 수량(" + tradeLine.fulfilled() + ")보다 많이 줄일 수 없습니다");
            }
            if (delta > 0) {
                added.add(new LineFulfillment(tradeLine.id(), delta, null));
            } else if (delta < 0) {
                removed.add(new LineFulfillment(tradeLine.id(), -delta, null));
            }
        }
        if (!added.isEmpty()) {
            documents.record(document.id(), added, null, actorId);
        }
        if (!removed.isEmpty()) {
            documents.revert(document.id(), removed, actorId);
        }
    }
}
