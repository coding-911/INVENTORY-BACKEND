package kr.co.unipoint.asset.delivery.application;

import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.delivery.domain.DeliveryRepository;
import kr.co.unipoint.asset.inventory.api.TransactionReversals;
import kr.co.unipoint.asset.project.api.TradeFulfillments;
import kr.co.unipoint.asset.project.api.TradeFulfillments.LineFulfillment;
import org.springframework.stereotype.Component;

/**
 * 발주 입고·창고 출고 취소가 거래 문서와 납품 회차에 하는 일 (재고 원장 처리 규칙 10절 "취소에 따른 연쇄 복원"). 거래 품목의 처리 수량을 되돌리고, 출고
 * 묶음 전체를 취소했으면 납품 회차를 취소한다. 출처가 거래 문서가 아닌 처리는 아무것도 하지 않는다.
 */
@Component
class DeliveryTransactionReversals implements TransactionReversals {

    private static final String ISSUE = "ISSUE";

    private final TradeFulfillments documents;
    private final DeliveryRepository deliveries;

    DeliveryTransactionReversals(TradeFulfillments documents, DeliveryRepository deliveries) {
        this.documents = documents;
        this.deliveries = deliveries;
    }

    @Override
    public void lock(Reversal reversal) {
        if (fromTradeDocument(reversal)) {
            documents.lock(reversal.sourceId());
        }
    }

    @Override
    public void reversed(Reversal reversal, UUID actorId) {
        if (!fromTradeDocument(reversal)) {
            return;
        }
        List<LineFulfillment> lines = reversal.lines().stream()
                .map(line -> new LineFulfillment(line.tradeLineId(), line.quantity(), null))
                .toList();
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

    private static boolean fromTradeDocument(Reversal reversal) {
        return ReceiptService.SOURCE_TRADE_DOCUMENT.equals(reversal.sourceType()) && reversal.sourceId() != null;
    }
}
