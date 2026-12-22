package kr.co.unipoint.asset.loan.application;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.inventory.api.TransactionReversals;
import kr.co.unipoint.asset.loan.domain.LoanDocument;
import kr.co.unipoint.asset.loan.domain.LoanDocumentRepository;
import kr.co.unipoint.asset.loan.domain.LoanSettlement;
import kr.co.unipoint.asset.loan.domain.LoanSettlementRepository;
import kr.co.unipoint.asset.project.api.TradeFulfillments;
import kr.co.unipoint.asset.project.api.TradeFulfillments.FulfillmentDocument;
import kr.co.unipoint.asset.project.api.TradeFulfillments.FulfillmentLine;
import kr.co.unipoint.asset.project.api.TradeFulfillments.LineFulfillment;
import org.springframework.stereotype.Component;

/**
 * 처리 취소가 대차 정산에 하는 일 (재고 원장 처리 규칙 10절, #83): 정산 처리 묶음(상환·반환·회수·현물 회수·소유 전환)을 취소하면 그 묶음의 정산 기록을 취소로 바꾸고
 * 품목의 정산 수량을 내린다(정산 완료였으면 진행 중으로). 전환이면 거래 문서의 처리 수량도 되돌리고, 남은 전환이 없으면 문서 연결을 푼다. 정산 묶음은 전체만 취소한다. 잠금 순서는 정산과 같다(거래 문서 → 대차
 * 문서 → 재고).
 */
@Component
class LoanSettlementReversals implements TransactionReversals {

    static final Set<String> SETTLEMENT_TYPES =
            Set.of("LOAN_IN_REPAY", "LOAN_IN_RETURN", "LOAN_OUT_RETURN", "LOAN_OUT_SETTLE", "OWNERSHIP_TRANSFER");

    private final LoanDocumentRepository documents;
    private final LoanSettlementRepository settlements;
    private final TradeFulfillments trades;

    LoanSettlementReversals(
            LoanDocumentRepository documents, LoanSettlementRepository settlements, TradeFulfillments trades) {
        this.documents = documents;
        this.settlements = settlements;
        this.trades = trades;
    }

    @Override
    public void lock(Reversal reversal) {
        lockAll(reversal);
    }

    @Override
    public void reversed(Reversal reversal, UUID actorId) {
        Locked locked = lockAll(reversal);
        if (locked == null) {
            return;
        }
        // 정산 묶음은 대차 문서 하나의 것이고 통째로 취소한다
        long converted = locked.settlements().stream()
                .filter(s -> s.tradeDocumentId() != null)
                .count();
        if (converted > 0) {
            locked.documents().values().stream()
                    .filter(d -> settlements.countPostedConversions(d.id()) == converted)
                    .forEach(d -> d.unlinkConversion(actorId));
        }
        Map<UUID, Map<UUID, Integer>> convertedByDocument = new TreeMap<>();
        for (LoanSettlement settlement : locked.settlements()) {
            LoanDocument document = locked.documents().values().stream()
                    .filter(d -> d.line(settlement.loanLineId()).isPresent())
                    .findFirst()
                    .orElseThrow();
            settlement.cancel(null, actorId);
            document.settle(document.line(settlement.loanLineId()).orElseThrow(), -settlement.quantity(), actorId);
            if (settlement.tradeDocumentId() != null) {
                convertedByDocument
                        .computeIfAbsent(settlement.tradeDocumentId(), k -> new LinkedHashMap<>())
                        .merge(settlement.settledProductId(), settlement.quantity(), Integer::sum);
            }
        }
        convertedByDocument.forEach((tradeDocumentId, byProduct) -> {
            FulfillmentDocument trade = locked.trades().get(tradeDocumentId);
            trades.revert(tradeDocumentId, fulfillments(trade, byProduct), actorId);
        });
        locked.documents().values().forEach(documents::saveAndFlush);
        settlements.saveAllAndFlush(locked.settlements());
    }

    private record Locked(
            List<LoanSettlement> settlements,
            Map<UUID, FulfillmentDocument> trades,
            Map<UUID, LoanDocument> documents) {}

    /** 정산 묶음이 아니면 null. 같은 트랜잭션에서 두 번 불러도 같은 행을 다시 잠글 뿐이다. */
    private Locked lockAll(Reversal reversal) {
        if (!"LOAN_DOCUMENT".equals(reversal.sourceType()) || !SETTLEMENT_TYPES.contains(reversal.transactionType())) {
            return null;
        }
        List<LoanSettlement> found = settlements.findPostedByTransaction(reversal.transactionId());
        if (found.isEmpty()) {
            return null;
        }
        Map<UUID, FulfillmentDocument> lockedTrades = new TreeMap<>();
        found.stream()
                .map(LoanSettlement::tradeDocumentId)
                .filter(id -> id != null)
                .collect(Collectors.toCollection(TreeSet::new))
                .forEach(id -> lockedTrades.put(id, trades.lock(id).orElseThrow()));
        Map<UUID, LoanDocument> lockedDocuments = new TreeMap<>();
        for (UUID id : settlements.loanIdsOfLines(
                found.stream().map(LoanSettlement::loanLineId).distinct().toList())) {
            lockedDocuments.put(id, documents.findForUpdate(id).orElseThrow());
        }
        return new Locked(settlements.lockPostedByTransaction(reversal.transactionId()), lockedTrades, lockedDocuments);
    }

    /** 제품마다 되돌릴 수량을 처리 수량이 있는 품목에서 줄 번호 순으로 나눈다(전환 문서의 처리 수량은 제품별 전환 수량이다, 점검 C9). */
    static List<LineFulfillment> fulfillments(FulfillmentDocument trade, Map<UUID, Integer> byProduct) {
        List<LineFulfillment> result = new ArrayList<>();
        Map<UUID, Integer> left = new LinkedHashMap<>(byProduct);
        for (FulfillmentLine line : trade.lines()) {
            int need = left.getOrDefault(line.productId(), 0);
            int take = Math.min(need, line.fulfilled());
            if (take > 0) {
                result.add(new LineFulfillment(line.id(), take, null));
                left.put(line.productId(), need - take);
            }
        }
        return result;
    }
}
