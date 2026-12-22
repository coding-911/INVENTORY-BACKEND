package kr.co.unipoint.asset.delivery.application;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.delivery.domain.Delivery;
import kr.co.unipoint.asset.delivery.domain.DeliveryRepository;
import kr.co.unipoint.asset.delivery.domain.DeliveryReturn;
import kr.co.unipoint.asset.delivery.domain.DeliveryReturnRepository;
import kr.co.unipoint.asset.delivery.domain.ReturnTargets;
import kr.co.unipoint.asset.inventory.api.TransactionReversals;
import kr.co.unipoint.asset.project.api.TradeFulfillments;
import kr.co.unipoint.asset.project.api.TradeFulfillments.FulfillmentDocument;
import kr.co.unipoint.asset.project.api.TradeFulfillments.FulfillmentLine;
import kr.co.unipoint.asset.project.api.TradeFulfillments.LineFulfillment;
import org.springframework.stereotype.Component;

/**
 * 처리 취소가 거래 문서·납품 회차·반품 기록에 하는 일 (재고 원장 처리 규칙 10절 "취소에 따른 연쇄 복원").
 *
 * <ul>
 *   <li>발주 입고·창고 출고: 거래 품목의 처리 수량을 되돌리고, 출고 묶음 전체를 취소했으면 납품 회차를 취소한다. 반품을 받은 회차의 출고는 취소할 수 없다.
 *   <li>고객 반품: 납품 품목의 반품 수량을 되돌리고 반품 기록을 취소로 표시하고, 매출 품목의 처리 수량을 다시 더한다(잔량이 모자라면 막는다).
 *   <li>공급사 반품: 교환 요청이면 매입 품목의 처리 수량을 다시 더하고(잔량이 모자라면 막는다), 환불이면 줄인 품목 수량과 처리 수량을 되돌린다.
 *   <li>오류 조정: 발주 품목에 더하거나 뺀 처리 수량을 되돌린다(뺀 것을 다시 더할 잔량이 모자라면 막는다).
 *   <li>교체해 주기: 문서를 바꾸지 않았으므로 할 일이 없다.
 * </ul>
 */
@Component
class DeliveryTransactionReversals implements TransactionReversals {

    private static final String ISSUE = "ISSUE";
    private static final String CUSTOMER_RETURN = "CUSTOMER_RETURN";
    private static final String SUPPLIER_RETURN = "SUPPLIER_RETURN";
    private static final String ADJUSTMENT = "ADJUSTMENT";
    private static final String UNREFUND_REASON = "공급사 반품 취소";

    private final TradeFulfillments documents;
    private final DeliveryRepository deliveries;
    private final DeliveryReturnRepository returns;
    private final ReturnTargets targets;

    DeliveryTransactionReversals(
            TradeFulfillments documents,
            DeliveryRepository deliveries,
            DeliveryReturnRepository returns,
            ReturnTargets targets) {
        this.documents = documents;
        this.deliveries = deliveries;
        this.returns = returns;
        this.targets = targets;
    }

    @Override
    public void lock(Reversal reversal) {
        switch (reversal.transactionType()) {
            case CUSTOMER_RETURN -> {
                lockReturnDeliveries(reversal);
                checkRemaining(documents.lockByLines(tradeLineIds(reversal)), reversal);
            }
            case SUPPLIER_RETURN -> {
                if (fromTradeDocument(reversal)) {
                    Optional<FulfillmentDocument> document = documents.lock(reversal.sourceId());
                    if (!ReturnService.REFUND.equals(reversal.reasonCode())) {
                        document.ifPresent(d -> checkRemaining(List.of(d), reversal));
                    }
                }
            }
            case ADJUSTMENT -> checkRemaining(documents.lockByLines(tradeLineIds(reversal)), reversal);
            case ISSUE -> {
                if (fromTradeDocument(reversal)) {
                    documents.lock(reversal.sourceId());
                }
                deliveries.findByTransactionId(reversal.transactionId()).ifPresent(delivery -> {
                    if (delivery.lines().stream().anyMatch(l -> l.returnedQuantity() > 0)) {
                        throw notAllowed("RETURNED", "반품을 받은 출고는 취소할 수 없습니다. 반품을 먼저 취소합니다");
                    }
                });
            }
            default -> {
                if (fromTradeDocument(reversal)) {
                    documents.lock(reversal.sourceId());
                }
            }
        }
    }

    @Override
    public void reversed(Reversal reversal, UUID actorId) {
        switch (reversal.transactionType()) {
            case CUSTOMER_RETURN -> unreturn(reversal, actorId);
            case SUPPLIER_RETURN -> {
                if (fromTradeDocument(reversal) && !reversal.lines().isEmpty()) {
                    List<LineFulfillment> lines = fulfillments(reversal);
                    if (ReturnService.REFUND.equals(reversal.reasonCode())) {
                        documents.unrefund(reversal.sourceId(), lines, UNREFUND_REASON, actorId);
                    } else {
                        documents.record(reversal.sourceId(), lines, reversal.transactionId(), actorId);
                    }
                }
            }
            case ADJUSTMENT -> unadjust(reversal, actorId);
            case "EXCHANGE" -> {}
            default -> {
                if (!fromTradeDocument(reversal)) {
                    return;
                }
                List<LineFulfillment> lines = fulfillments(reversal);
                if (!lines.isEmpty()) {
                    documents.revert(reversal.sourceId(), lines, actorId);
                }
                if (ISSUE.equals(reversal.transactionType()) && reversal.whole()) {
                    deliveries.findByTransactionId(reversal.transactionId()).ifPresent(delivery -> {
                        delivery.cancel(actorId);
                        deliveries.saveAndFlush(delivery);
                    });
                }
            }
        }
    }

    /** 오류 조정 취소: 늘린 것은 빼고 줄인 것은 다시 더한다. 거래 품목이 없는 조정(실사 조정 등)은 할 일이 없다. */
    private void unadjust(Reversal reversal, UUID actorId) {
        Map<UUID, Integer> changed = reversal.lines().stream()
                .collect(Collectors.toMap(ReversedTradeLine::tradeLineId, ReversedTradeLine::quantity));
        for (FulfillmentDocument document : documents.lockByLines(tradeLineIds(reversal))) {
            List<LineFulfillment> added = new ArrayList<>();
            List<LineFulfillment> removed = new ArrayList<>();
            for (FulfillmentLine line : document.lines()) {
                int quantity = changed.getOrDefault(line.id(), 0);
                if (quantity > 0) {
                    removed.add(new LineFulfillment(line.id(), quantity, null));
                } else if (quantity < 0) {
                    added.add(new LineFulfillment(line.id(), -quantity, null));
                }
            }
            if (!added.isEmpty()) {
                documents.record(document.id(), added, reversal.transactionId(), actorId);
            }
            if (!removed.isEmpty()) {
                documents.revert(document.id(), removed, actorId);
            }
        }
    }

    /** 고객 반품 취소: 반품 수량을 되돌리고 기록을 취소로 표시하고 매출 품목에 다시 더한다. */
    private void unreturn(Reversal reversal, UUID actorId) {
        Map<UUID, Delivery> locked = lockReturnDeliveries(reversal);
        List<DeliveryReturn> recorded = returns.findByTransactionIdAndCancelledAtIsNull(reversal.transactionId());
        Map<UUID, UUID> deliveryOfLine = targets.deliveriesOf(recorded.stream()
                .map(DeliveryReturn::deliveryLineId)
                .filter(id -> id != null)
                .toList());
        Map<UUID, Map<UUID, Integer>> recording = new LinkedHashMap<>();
        for (DeliveryReturn r : recorded) {
            if (r.deliveryLineId() != null) {
                Delivery delivery = locked.get(deliveryOfLine.get(r.deliveryLineId()));
                UUID salesLineId = delivery.unreturnLine(r.deliveryLineId(), r.quantity(), actorId)
                        .salesLineId();
                if (salesLineId != null && delivery.salesDocumentId() != null) {
                    recording
                            .computeIfAbsent(delivery.salesDocumentId(), k -> new LinkedHashMap<>())
                            .merge(salesLineId, r.quantity(), Integer::sum);
                }
            }
            r.cancel(actorId);
        }
        locked.values().forEach(deliveries::saveAndFlush);
        returns.saveAllAndFlush(recorded);
        recording.forEach((documentId, byLine) -> documents.record(
                documentId,
                byLine.entrySet().stream()
                        .map(e -> new LineFulfillment(e.getKey(), e.getValue(), null))
                        .toList(),
                reversal.transactionId(),
                actorId));
    }

    /** 반품 기록이 가리키는 회차를 id 순서로 잠근다. */
    private Map<UUID, Delivery> lockReturnDeliveries(Reversal reversal) {
        List<UUID> lineIds = returns.findByTransactionIdAndCancelledAtIsNull(reversal.transactionId()).stream()
                .map(DeliveryReturn::deliveryLineId)
                .filter(id -> id != null)
                .toList();
        Map<UUID, Delivery> locked = new TreeMap<>();
        targets.deliveriesOf(lineIds).values().forEach(id -> locked.put(id, null));
        locked.replaceAll((id, ignored) -> deliveries.findForUpdate(id).orElseThrow());
        return locked;
    }

    /** 처리 수량에 다시 더할 수량. 오류 조정은 줄인 것(음수)만 다시 더한다. */
    private static int restored(Reversal reversal, ReversedTradeLine line) {
        return ADJUSTMENT.equals(reversal.transactionType()) ? -line.quantity() : line.quantity();
    }

    /** 다시 더할 거래 품목의 잔량이 모자라면 막는다(그 사이 다시 출고·입고했다). 잔량 마감된 품목은 마감 수량에서 가져온다. */
    private static void checkRemaining(List<FulfillmentDocument> locked, Reversal reversal) {
        Map<UUID, FulfillmentLine> lineById = locked.stream()
                .flatMap(d -> d.lines().stream())
                .collect(Collectors.toMap(FulfillmentLine::id, Function.identity()));
        for (ReversedTradeLine line : reversal.lines()) {
            FulfillmentLine tradeLine = lineById.get(line.tradeLineId());
            if (tradeLine != null && !tradeLine.closed() && tradeLine.remaining() < restored(reversal, line)) {
                throw notAllowed("TRADE_LINE_REMAINING", "그 뒤 같은 품목을 다시 처리해 잔량이 모자랍니다");
            }
        }
    }

    private static List<UUID> tradeLineIds(Reversal reversal) {
        return reversal.lines().stream().map(ReversedTradeLine::tradeLineId).toList();
    }

    private static List<LineFulfillment> fulfillments(Reversal reversal) {
        return reversal.lines().stream()
                .map(line -> new LineFulfillment(line.tradeLineId(), line.quantity(), null))
                .toList();
    }

    private static boolean fromTradeDocument(Reversal reversal) {
        return ReceiptService.SOURCE_TRADE_DOCUMENT.equals(reversal.sourceType()) && reversal.sourceId() != null;
    }

    private static BusinessException notAllowed(String reason, String message) {
        return new BusinessException(ErrorCode.REVERSAL_NOT_ALLOWED, message, null, Map.of("reason", reason));
    }
}
