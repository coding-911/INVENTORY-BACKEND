package kr.co.unipoint.asset.inventory.application;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.Corrected;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.Correction;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.SerialEquipments;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.DeliveryEvent;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.Exchanged;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.ReversalEvent;
import kr.co.unipoint.asset.inventory.api.StockAllocations.ReversedStock;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.api.TransactionReversals;
import kr.co.unipoint.asset.inventory.api.TransactionReversals.Reversal;
import kr.co.unipoint.asset.inventory.api.TransactionReversals.ReversedLoanLine;
import kr.co.unipoint.asset.inventory.api.TransactionReversals.ReversedTradeLine;
import kr.co.unipoint.asset.inventory.application.CorrectionEquipment.Pending;
import kr.co.unipoint.asset.inventory.application.CorrectionEquipment.SerialKey;
import kr.co.unipoint.asset.inventory.domain.InventoryRecords;
import kr.co.unipoint.asset.inventory.domain.InventoryRecords.LaterTransaction;
import kr.co.unipoint.asset.inventory.domain.LedgerEntry;
import kr.co.unipoint.asset.inventory.domain.LedgerEntryRepository;
import kr.co.unipoint.asset.inventory.domain.StockKey;
import kr.co.unipoint.asset.inventory.domain.StockPosting;
import kr.co.unipoint.asset.inventory.domain.StockTransaction;
import kr.co.unipoint.asset.inventory.domain.StockTransactionRepository;
import kr.co.unipoint.asset.inventory.domain.TransactionType;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 처리 취소 (API 목록 "처리 취소", 재고 원장 처리 규칙 10절, INV-10·11·12). 원래 줄을 지우지 않고 반대 수량 줄을 원래 업무 날짜로 만든다(유형 REVERSAL,
 * 원래 묶음을 가리킴). 짝(이동·검수 판정·교체)은 함께 취소하고, 출고·고객 반품·교체해 주기·공급사 반품은 묶음 전체만 취소한다(납품·반품 기록을 함께
 * 되돌린다).
 *
 * <p>장비는 원래 처리 전 자리로 되돌리고, 들여온 처리(초기 재고·입고)의 취소면 입고 취소로 끝낸다. 고객에게서 돌려받은 장비(고객 반품·교체 회수)는 원래 묶음의
 * 프로젝트·납품처로 다시 납품 완료가 되고, 교체해 주기 취소는 두 장비의 연결과 승계한 보증을 지운다. 출처(거래 문서·납품)는 {@link
 * TransactionReversals} 구현이 되돌린다.
 */
@Service
public class ReversalService {

    /** 묶음 전체만 취소하는 처리. 납품·반품 기록이 묶음 단위다. */
    private static final Set<TransactionType> WHOLE_ONLY = Set.of(
            TransactionType.ISSUE,
            TransactionType.CUSTOMER_RETURN,
            TransactionType.EXCHANGE,
            TransactionType.SUPPLIER_RETURN,
            TransactionType.LOAN_IN_REPAY,
            TransactionType.LOAN_IN_RETURN,
            TransactionType.LOAN_OUT_RETURN,
            TransactionType.LOAN_OUT_SETTLE,
            TransactionType.OWNERSHIP_TRANSFER);

    /** 고객에게서 장비를 돌려받은 처리. 취소하면 장비가 다시 납품 완료가 된다. */
    private static final Set<TransactionType> FROM_CUSTOMER =
            Set.of(TransactionType.CUSTOMER_RETURN, TransactionType.EXCHANGE);

    private final StockLedger ledger;
    private final StockTransactionRepository transactions;
    private final LedgerEntryRepository entries;
    private final InventoryRecords records;
    private final SerialEquipments equipments;
    private final ObjectProvider<TransactionReversals> sources;
    private final CorrectionEquipment correctionEquipment;

    ReversalService(
            StockLedger ledger,
            StockTransactionRepository transactions,
            LedgerEntryRepository entries,
            InventoryRecords records,
            SerialEquipments equipments,
            ObjectProvider<TransactionReversals> sources,
            CorrectionEquipment correctionEquipment) {
        this.ledger = ledger;
        this.transactions = transactions;
        this.entries = entries;
        this.records = records;
        this.equipments = equipments;
        this.sources = sources;
        this.correctionEquipment = correctionEquipment;
    }

    /**
     * 검사 순서: 묶음(없음 404) → 권한(초기 재고 취소는 {@code STOCK_ADJUST}, 403) → 업무 날짜(원래 날짜, 마감된 달 {@code PERIOD_CLOSED}) → 취소할
     * 수 있는지({@code REVERSAL_NOT_ALLOWED}) → 줄(없는 줄 400) → 실사 잠금 → 현재 재고({@code STOCK_INSUFFICIENT}·{@code
     * STOCK_NEGATIVE_ON_PAST_DATE}) → 장비 뒤 처리({@code REVERSAL_NOT_ALLOWED}).
     *
     * <p>{@code REVERSAL_NOT_ALLOWED}의 {@code details.reason}: {@code NOT_POSTED}(승인 대기·반려 묶음), {@code REVERSAL_LINE}(취소 묶음), {@code ALREADY_REVERSED}({@code
     * lineIds}), {@code WHOLE_TRANSACTION_ONLY}(출고·고객 반품·교체해 주기·공급사 반품·대차 정산의 일부), {@code LATER_TRANSACTIONS}({@code transactions}: 뒤 처리 id·번호·유형),
     * {@code SUPPLIER_RETURNED}(공급사에 반품한 것보다 적게 남는 입고 취소). 문서·납품 쪽 이유({@code RETURNED}·{@code TRADE_LINE_REMAINING})는
     * {@code TransactionReversals} 구현이 낸다.
     *
     * @param lineIds 비우면 아직 취소하지 않은 줄 전체
     * @param canCorrectRecords {@code RECORD_CORRECT}가 있으면 7일보다 지난 날짜와 실사 중 범위도 된다
     * @param canAdjust {@code STOCK_ADJUST}가 있는지. 초기 재고 취소에 필요하고, 있으면 7일 제한이 없다
     * @return 만든 취소 묶음 id
     */
    @Transactional
    public UUID reverse(
            UUID transactionId,
            String reason,
            List<UUID> lineIds,
            String requestId,
            boolean canCorrectRecords,
            boolean canAdjust,
            UUID actorId) {
        StockTransaction original =
                transactions.findForUpdate(transactionId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return reverse(original, reason, lineIds, requestId, canCorrectRecords, canAdjust, false, actorId)
                .transactionId();
    }

    /**
     * 처리 정정: 원래 묶음의 아직 취소하지 않은 줄을 모두 취소하고, {@code redo}로 원래 유형의 처리를 다시 기록한 뒤 그 묶음이 원래 묶음을 가리키게 한다(재고 원장
     * 처리 규칙 2절 "정정"). 한 트랜잭션이라 어느 쪽이 막혀도 둘 다 저장되지 않는다. 취소 묶음의 중복 요청 키는 {@code requestId + ":reversal"}.
     *
     * <p>검사 순서: 묶음(없음·유형 다름 404) → 처리 취소의 검사({@link #reverse}) → 다시 기록하는 처리의 검사.
     */
    @Transactional
    public Corrected correct(
            UUID transactionId,
            TransactionType type,
            String reason,
            String requestId,
            boolean canCorrectRecords,
            boolean canAdjust,
            UUID actorId,
            Function<Correction, UUID> redo) {
        return ledger.deferAllocationChecks(
                () -> correctNow(transactionId, type, reason, requestId, canCorrectRecords, canAdjust, actorId, redo));
    }

    /** {@link #correct}. 배정은 취소·다시 기록이 모두 끝난 뒤 본다({@link StockLedger#deferAllocationChecks}). */
    private Corrected correctNow(
            UUID transactionId,
            TransactionType type,
            String reason,
            String requestId,
            boolean canCorrectRecords,
            boolean canAdjust,
            UUID actorId,
            Function<Correction, UUID> redo) {
        StockTransaction original = transactions
                .findForUpdate(transactionId)
                .filter(t -> t.transactionType() == type)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        Reversed reversed = reverse(
                original, reason, List.of(), requestId + ":reversal", canCorrectRecords, canAdjust, true, actorId);
        Map<UUID, Integer> tradeLines = reversed.tradeLines().stream()
                .collect(Collectors.toMap(ReversedTradeLine::tradeLineId, ReversedTradeLine::quantity));
        UUID correctionId = correctionEquipment.during(
                reversed.reusable(),
                actorId,
                () -> redo.apply(new Correction(transactionId, original.sourceId(), tradeLines)));
        StockTransaction correction = transactions
                .findForUpdate(correctionId)
                .orElseThrow(() -> new IllegalStateException("다시 기록한 묶음이 없습니다: " + correctionId));
        correction.correctionOf(transactionId, reason);
        transactions.saveAndFlush(correction);
        return new Corrected(reversed.transactionId(), correctionId);
    }

    private Reversed reverse(
            StockTransaction original,
            String reason,
            List<UUID> lineIds,
            String requestId,
            boolean canCorrectRecords,
            boolean canAdjust,
            boolean correcting,
            UUID actorId) {
        UUID transactionId = original.id();
        TransactionType type = original.transactionType();
        if (!original.posted()) {
            throw notAllowed(null, Map.of("reason", "NOT_POSTED"));
        }
        boolean opening = type == TransactionType.OPENING;
        if (opening && !canAdjust) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "초기 재고 취소는 재고 조정 권한이 있어야 합니다", null, null);
        }
        ledger.checkDate(original.businessDate(), canCorrectRecords || opening);
        if (type == TransactionType.REVERSAL) {
            throw notAllowed("INV-11", Map.of("reason", "REVERSAL_LINE"));
        }
        List<LedgerEntry> all = entries.findByTransactionIdOrderByLineNo(transactionId);
        Set<UUID> reversed = entries
                .findByReversalOfEntryIdIn(all.stream().map(LedgerEntry::id).toList())
                .stream()
                .map(LedgerEntry::reversalOfEntryId)
                .collect(Collectors.toSet());
        List<LedgerEntry> selected = select(all, lineIds, reversed);
        boolean whole = selected.size() + reversed.size() == all.size();
        if (WHOLE_ONLY.contains(type) && selected.size() != all.size()) {
            throw notAllowed(null, Map.of("reason", "WHOLE_TRANSACTION_ONLY"));
        }
        Set<UUID> equipmentIds = selected.stream()
                .map(LedgerEntry::equipmentId)
                .filter(id -> id != null)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        checkNoLaterTransactions(transactionId, equipmentIds);
        List<StockKey> keys = selected.stream().map(LedgerEntry::key).toList();
        ledger.checkCounting(keys, canCorrectRecords);

        Reversal reversal = new Reversal(
                transactionId,
                type.name(),
                original.sourceType(),
                original.sourceId(),
                original.reasonCode(),
                whole,
                tradeLines(type, selected),
                loanLines(selected));
        sources.orderedStream().forEach(source -> source.lock(reversal));
        checkNotSupplierReturned(original, selected);
        ledger.revertAllocations(transactionId, reversedStock(selected), actorId);
        StockPosting posting = new StockPosting();
        for (LedgerEntry entry : selected) {
            posting.add(entry.key(), -entry.quantityDelta());
        }
        ledger.apply(posting, original.businessDate());
        if (!equipmentIds.isEmpty()) {
            equipments.lock(equipmentIds);
            checkNoLaterTransactions(transactionId, equipmentIds);
        }

        StockTransaction transaction = ledger.startReversal(original, requestId, reason, actorId);
        Map<UUID, UUID> pairIds = new HashMap<>();
        List<LedgerEntry> lines = new ArrayList<>();
        for (LedgerEntry entry : selected) {
            UUID pairId =
                    entry.pairId() == null ? null : pairIds.computeIfAbsent(entry.pairId(), k -> UUID.randomUUID());
            lines.add(transaction.reversalLine(lines.size() + 1, entry, pairId));
        }
        List<LedgerEntry> saved = ledger.write(lines);
        List<ReversalEvent> events = equipmentEvents(selected, saved, original, reason);
        if (FROM_CUSTOMER.contains(type)) {
            redeliver(events, selected, original, reason, actorId);
            events = events.stream().filter(e -> e.toLocationId() != null).toList();
        }
        Map<SerialKey, Pending> reusable = correcting ? reusable(selected, saved, events, original, reason) : Map.of();
        List<ReversalEvent> now = events.stream()
                .filter(e -> reusable.values().stream()
                        .noneMatch(p -> p.equipmentId().equals(e.equipmentId())))
                .toList();
        if (!now.isEmpty()) {
            equipments.recordReversal(now, actorId);
        }
        sources.orderedStream().forEach(source -> source.reversed(reversal, actorId));
        return new Reversed(transaction.id(), reversal.lines(), reusable);
    }

    /**
     * 고객에게서 돌려받은 장비(나간 줄 없이 들어온 줄만 있음)를 원래 묶음의 프로젝트·납품처로 다시 납품 완료로 만든다. 교체해 주기면 회수 장비와 대체 장비의
     * 연결·승계 보증을 먼저 지운다(대체 장비는 나간 줄의 자리로 돌아간다).
     */
    private void redeliver(
            List<ReversalEvent> events,
            List<LedgerEntry> selected,
            StockTransaction original,
            String reason,
            UUID actorId) {
        if (original.transactionType() == TransactionType.EXCHANGE) {
            Map<UUID, UUID[]> byPair = new LinkedHashMap<>();
            for (LedgerEntry entry : selected) {
                UUID[] pair = byPair.computeIfAbsent(entry.pairId(), k -> new UUID[2]);
                pair[entry.quantityDelta() > 0 ? 0 : 1] = entry.equipmentId();
            }
            equipments.undoExchange(
                    byPair.values().stream()
                            .map(p -> new Exchanged(p[0], p[1], null, null, reason))
                            .toList(),
                    actorId);
        }
        List<DeliveryEvent> deliveries = events.stream()
                .filter(e -> e.toLocationId() == null)
                .map(e -> new DeliveryEvent(
                        e.equipmentId(),
                        TransactionType.REVERSAL.name(),
                        original.businessDate(),
                        original.sourceId(),
                        original.counterpartyPartnerId(),
                        e.ledgerEntryId(),
                        reason))
                .toList();
        if (!deliveries.isEmpty()) {
            equipments.recordDelivery(deliveries, actorId);
        }
    }

    /**
     * @param tradeLines 취소한 줄 중 거래 품목에 연결된 것(거래 품목마다 합친 수량)
     * @param reusable 정정이면 들여온 시리얼 장비(제품·시리얼 → 장비). 다시 기록할 때 이어 쓰고, 남은 것만 입고 취소한다
     */
    private record Reversed(UUID transactionId, List<ReversedTradeLine> tradeLines, Map<SerialKey, Pending> reusable) {}

    /**
     * 정정에서 이어 쓸 수 있는 장비: 들여온 처리의 취소(되돌아갈 자리 없음)이고 시리얼이 있는 장비. 이어 쓰면 제자리 취소 이력을, 아니면 입고 취소를 남긴다.
     */
    private Map<SerialKey, Pending> reusable(
            List<LedgerEntry> selected,
            List<LedgerEntry> saved,
            List<ReversalEvent> events,
            StockTransaction original,
            String reason) {
        List<ReversalEvent> incoming =
                events.stream().filter(e -> e.toLocationId() == null).toList();
        if (incoming.isEmpty()) {
            return Map.of();
        }
        Map<UUID, String> serials = equipments.serialsOf(
                incoming.stream().map(ReversalEvent::equipmentId).toList());
        Map<UUID, LedgerEntry> entryByEquipment = new HashMap<>();
        for (LedgerEntry entry : selected) {
            if (entry.equipmentId() != null) {
                entryByEquipment.putIfAbsent(entry.equipmentId(), entry);
            }
        }
        Map<SerialKey, Pending> result = new LinkedHashMap<>();
        for (ReversalEvent cancel : incoming) {
            String serial = serials.get(cancel.equipmentId());
            if (serial == null) {
                continue;
            }
            LedgerEntry in = entryByEquipment.get(cancel.equipmentId());
            ReversalEvent inPlace = new ReversalEvent(
                    cancel.equipmentId(),
                    original.businessDate(),
                    in.locationId(),
                    in.stockCondition(),
                    cancel.ledgerEntryId(),
                    reason);
            result.put(
                    new SerialKey(in.key().productId(), serial),
                    new Pending(
                            cancel.equipmentId(), in.key().ownerType(), in.key().ownerPartnerId(), inPlace, cancel));
        }
        return result;
    }

    /** 고른 줄과 그 짝. 비우면 아직 취소하지 않은 줄 전체. 이미 취소된 줄이 있으면 막는다(INV-10). */
    private static List<LedgerEntry> select(List<LedgerEntry> all, List<UUID> lineIds, Set<UUID> reversed) {
        if (lineIds == null || lineIds.isEmpty()) {
            List<LedgerEntry> open =
                    all.stream().filter(e -> !reversed.contains(e.id())).toList();
            if (open.isEmpty()) {
                throw notAllowed("INV-10", alreadyReversed(reversed));
            }
            return open;
        }
        Map<UUID, LedgerEntry> byId = all.stream().collect(Collectors.toMap(LedgerEntry::id, e -> e));
        Set<UUID> pairIds = new LinkedHashSet<>();
        for (UUID lineId : lineIds) {
            LedgerEntry entry = byId.get(lineId);
            if (entry == null) {
                throw BusinessException.invalidField("lineIds", "NOT_FOUND", "이 처리의 줄이 아닙니다");
            }
            if (entry.pairId() != null) {
                pairIds.add(entry.pairId());
            }
        }
        Set<UUID> wanted = new LinkedHashSet<>(lineIds);
        List<LedgerEntry> selected = all.stream()
                .filter(e -> wanted.contains(e.id()) || (e.pairId() != null && pairIds.contains(e.pairId())))
                .toList();
        List<UUID> already = selected.stream()
                .map(LedgerEntry::id)
                .filter(reversed::contains)
                .toList();
        if (!already.isEmpty()) {
            throw notAllowed("INV-10", alreadyReversed(already));
        }
        return selected;
    }

    /**
     * 입고를 취소하면 공급사에 반품한 것보다 적게 남게 되면 막는다(공급사 반품을 먼저 취소). 발주 입고는 품목마다 들어와 남은 수량, 발주 외 입고는 그 입고를 출처로 한
     * 반품을 뺀 제품마다 남은 수량과 비교한다. 문서 잠금({@code source.lock}) 뒤에 보아 같은 품목의 공급사 반품과 겹치지 않는다(발주 외 입고는 원래 묶음 잠금).
     */
    private void checkNotSupplierReturned(StockTransaction original, List<LedgerEntry> selected) {
        TransactionType type = original.transactionType();
        boolean receipt = type == TransactionType.RECEIPT;
        if (!receipt && type != TransactionType.UNPLANNED_RECEIPT) {
            return;
        }
        Map<UUID, Integer> reversing = new LinkedHashMap<>();
        for (LedgerEntry entry : selected) {
            UUID key = receipt ? entry.tradeLineId() : entry.key().productId();
            if (key != null && entry.quantityDelta() > 0) {
                reversing.merge(key, entry.quantityDelta(), Integer::sum);
            }
        }
        Map<UUID, Integer> remaining = receipt
                ? records.receivedByTradeLine(reversing.keySet())
                : records.returnableFromUnplanned(original.id(), reversing.keySet());
        for (Map.Entry<UUID, Integer> e : reversing.entrySet()) {
            if (remaining.getOrDefault(e.getKey(), 0) < e.getValue()) {
                throw notAllowed(null, Map.of("reason", "SUPPLIER_RETURNED"));
            }
        }
    }

    private void checkNoLaterTransactions(UUID transactionId, Set<UUID> equipmentIds) {
        List<LaterTransaction> later = records.laterEquipmentTransactions(transactionId, equipmentIds);
        if (!later.isEmpty()) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("reason", "LATER_TRANSACTIONS");
            details.put(
                    "transactions",
                    later.stream()
                            .map(t -> Map.of(
                                    "id",
                                    t.id(),
                                    "transactionNo",
                                    t.transactionNo(),
                                    "transactionType",
                                    t.transactionType()))
                            .toList());
            throw notAllowed("INV-12", details);
        }
    }

    /** 취소하는 줄 중 들어왔던(양수) 자사 소유 정상·검수 대기 수량. 제품·상태마다 합친다. 배정 전환을 되돌리는 한도다. */
    private static List<ReversedStock> reversedStock(List<LedgerEntry> selected) {
        Map<StockKeyPart, Integer> sums = new LinkedHashMap<>();
        for (LedgerEntry entry : selected) {
            StockCondition condition = entry.stockCondition();
            if (entry.quantityDelta() > 0
                    && entry.key().ownerType() == OwnerType.OWN
                    && (condition == StockCondition.AVAILABLE || condition == StockCondition.INSPECTION)) {
                sums.merge(new StockKeyPart(entry.key().productId(), condition), entry.quantityDelta(), Integer::sum);
            }
        }
        return sums.entrySet().stream()
                .map(e -> new ReversedStock(e.getKey().productId(), e.getKey().condition(), e.getValue()))
                .toList();
    }

    private record StockKeyPart(UUID productId, StockCondition condition) {}

    /** 대차 품목마다 들어온 줄(+)의 수량 합. 대여 출고처럼 짝 줄이면 두 줄에 모두 대차 품목이 있어 한쪽만 센다. */
    private static List<ReversedLoanLine> loanLines(List<LedgerEntry> selected) {
        Map<UUID, Integer> byLine = new LinkedHashMap<>();
        for (LedgerEntry entry : selected) {
            if (entry.loanLineId() != null && entry.quantityDelta() > 0) {
                byLine.merge(entry.loanLineId(), entry.quantityDelta(), Integer::sum);
            }
        }
        return byLine.entrySet().stream()
                .map(e -> new ReversedLoanLine(e.getKey(), e.getValue()))
                .toList();
    }

    /** 거래 품목마다 원래 처리가 바꾼 수량. 조정은 늘리고 줄인 것을 더해 부호를 남기고(0이면 뺀다), 나머지는 양수다. */
    private static List<ReversedTradeLine> tradeLines(TransactionType type, List<LedgerEntry> selected) {
        Map<UUID, Integer> byLine = new LinkedHashMap<>();
        for (LedgerEntry entry : selected) {
            if (entry.tradeLineId() != null) {
                int quantity =
                        type == TransactionType.ADJUSTMENT ? entry.quantityDelta() : Math.abs(entry.quantityDelta());
                byLine.merge(entry.tradeLineId(), quantity, Integer::sum);
            }
        }
        return byLine.entrySet().stream()
                .filter(e -> e.getValue() != 0)
                .map(e -> new ReversedTradeLine(e.getKey(), e.getValue()))
                .toList();
    }

    /**
     * 장비마다 원래 처리 전 자리: 그 장비가 나간 줄(음수)의 위치·상태. 나간 줄이 없으면(초기 재고·입고) 입고 취소. 이력은 되돌아간 쪽 취소 줄(없으면 나간 쪽)을
     * 가리킨다.
     */
    private static List<ReversalEvent> equipmentEvents(
            List<LedgerEntry> selected, List<LedgerEntry> saved, StockTransaction original, String reason) {
        Map<UUID, LedgerEntry> reversalOf =
                saved.stream().collect(Collectors.toMap(LedgerEntry::reversalOfEntryId, e -> e));
        Map<UUID, List<LedgerEntry>> byEquipment = new LinkedHashMap<>();
        for (LedgerEntry entry : selected) {
            if (entry.equipmentId() != null) {
                byEquipment
                        .computeIfAbsent(entry.equipmentId(), k -> new ArrayList<>())
                        .add(entry);
            }
        }
        List<ReversalEvent> events = new ArrayList<>();
        byEquipment.forEach((equipmentId, lines) -> {
            LedgerEntry out = lines.stream()
                    .filter(e -> e.quantityDelta() < 0)
                    .findFirst()
                    .orElse(null);
            if (out == null) {
                events.add(new ReversalEvent(
                        equipmentId,
                        original.businessDate(),
                        null,
                        null,
                        reversalOf.get(lines.getFirst().id()).id(),
                        reason));
            } else {
                events.add(new ReversalEvent(
                        equipmentId,
                        original.businessDate(),
                        out.locationId(),
                        out.stockCondition(),
                        reversalOf.get(out.id()).id(),
                        reason,
                        out.key().ownerType(),
                        out.key().ownerPartnerId()));
            }
        });
        return events;
    }

    private static Map<String, Object> alreadyReversed(Collection<UUID> lineIds) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("reason", "ALREADY_REVERSED");
        details.put("lineIds", List.copyOf(lineIds));
        return details;
    }

    private static BusinessException notAllowed(String invariant, Map<String, Object> details) {
        return new BusinessException(ErrorCode.REVERSAL_NOT_ALLOWED, null, invariant, details);
    }
}
