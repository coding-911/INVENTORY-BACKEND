package kr.co.unipoint.asset.inventory.application;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.OwnedProduct;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockAllocations;
import kr.co.unipoint.asset.inventory.api.StockAllocations.ReceivedStock;
import kr.co.unipoint.asset.inventory.api.StockAllocations.ReversedStock;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.domain.BusinessDateRule;
import kr.co.unipoint.asset.inventory.domain.ClosingRecords;
import kr.co.unipoint.asset.inventory.domain.InventoryRecords;
import kr.co.unipoint.asset.inventory.domain.LedgerEntry;
import kr.co.unipoint.asset.inventory.domain.LedgerEntryRepository;
import kr.co.unipoint.asset.inventory.domain.StockBalances;
import kr.co.unipoint.asset.inventory.domain.StockKey;
import kr.co.unipoint.asset.inventory.domain.StockPosting;
import kr.co.unipoint.asset.inventory.domain.StockTransaction;
import kr.co.unipoint.asset.inventory.domain.StockTransactionRepository;
import kr.co.unipoint.asset.inventory.domain.TransactionType;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * 재고를 움직이는 처리의 공통 단계 (API 명세서 1.10, 재고 원장 처리 규칙 9절). 처리마다 서비스가 이 순서로 부른다: 업무 날짜 → 실사 잠금 → 현재 재고 잠금·수량·지난
 * 날짜 → (장비) → 처리 묶음·원장 줄 저장. 모두 호출하는 쪽 트랜잭션 안에서 부른다.
 */
@Component
class StockLedger {

    private static final DateTimeFormatter NUMBER_DATE = DateTimeFormatter.BASIC_ISO_DATE;

    private final Clock clock;
    private final InventoryRecords records;
    private final ClosingRecords closings;
    private final StockBalances balances;
    private final StockTransactionRepository transactions;
    private final LedgerEntryRepository entries;
    private final CountRecount recount;
    private final ObjectProvider<StockAllocations> allocations;

    StockLedger(
            Clock clock,
            InventoryRecords records,
            ClosingRecords closings,
            StockBalances balances,
            StockTransactionRepository transactions,
            LedgerEntryRepository entries,
            CountRecount recount,
            ObjectProvider<StockAllocations> allocations) {
        this.clock = clock;
        this.records = records;
        this.closings = closings;
        this.balances = balances;
        this.transactions = transactions;
        this.entries = entries;
        this.recount = recount;
        this.allocations = allocations;
    }

    LocalDate today() {
        return LocalDate.now(clock);
    }

    /**
     * 업무 날짜: 미래 → {@code BUSINESS_DATE_FUTURE}, 7일보다 지남 → {@code BUSINESS_DATE_TOO_OLD}, 마감된 달 → {@code PERIOD_CLOSED} (INV-15·16·46).
     * 그 달을 공유 잠금해 이 처리가 끝날 때까지 그 달이 마감되지 않게 한다({@link ClosingRecords}).
     *
     * @param noDayLimit {@code RECORD_CORRECT} 권한자이거나 {@code STOCK_ADJUST} 동작이면 true
     */
    void checkDate(LocalDate businessDate, boolean noDayLimit) {
        BusinessDateRule.check(businessDate, today(), noDayLimit);
        if (closings.lockForPosting(YearMonth.from(businessDate))) {
            throw new BusinessException(ErrorCode.PERIOD_CLOSED, null, "INV-46", null);
        }
    }

    /**
     * 진행 중 실사 범위면 400 {@code STOCK_COUNT_LOCKED}, {@code details.countNos}에 실사 번호 (INV-48). {@code RECORD_CORRECT} 권한자는 통과하고, 그
     * 처리의 원장 줄을 쓸 때({@link #write}) 실사의 장부 수량을 고치고 그 제품을 다시 세게 한다(#31·#85).
     */
    void checkCounting(Collection<StockKey> keys, boolean canCorrectRecords) {
        if (canCorrectRecords) {
            return;
        }
        List<String> counting = records.countingNumbers(keys);
        if (!counting.isEmpty()) {
            throw new BusinessException(ErrorCode.STOCK_COUNT_LOCKED, null, "INV-48", Map.of("countNos", counting));
        }
    }

    /** 창고 출고가 아닌 처리. {@link #apply(StockPosting, LocalDate, boolean)}. */
    void apply(StockPosting posting, LocalDate businessDate) {
        apply(posting, businessDate, false);
    }

    /**
     * 현재 재고 행을 재고 키 순서로 잠그고(없으면 0으로 만듦), 바뀐 뒤 음수가 되지 않는지(INV-03), 지난 날짜면 그날부터 오늘까지 날마다 음수가 되지 않는지(INV-14)
     * 본 뒤 더한다. 자사 창고 정상 재고가 주는 제품·소유가 있으면 그 제품·소유의 자사 창고 정상 재고 행을 모두 함께 잠그고, 바뀐 뒤 합이 보유 배정보다 적지 않은지
     * 본다(INV-35·36, {@link StockAllocations#checkCovered}). 다른 행까지 잠가야 위치가 다른 두 처리가 함께 줄여 배정을 깨는 일을 막는다.
     *
     * @param issuing 창고 출고면 true. 배정 부족을 {@code ALLOCATED_TO_OTHER_PROJECT}로 알린다
     */
    void apply(StockPosting posting, LocalDate businessDate, boolean issuing) {
        PENDING_RECEIVED.remove();
        StockAllocations guard = allocations.getIfAvailable();
        Set<OwnedProduct> shrinking =
                guard == null ? Set.of() : shrinkingInternal(posting, StockCondition.AVAILABLE, false);
        Set<OwnedProduct> inspectionShrinking =
                guard == null ? Set.of() : shrinkingInternal(posting, StockCondition.INSPECTION, true);
        if (!inspectionShrinking.isEmpty()) {
            guard.lockReceived(
                    inspectionShrinking.stream().map(OwnedProduct::productId).collect(Collectors.toSet()));
        }
        Set<StockKey> internalKeys = new TreeSet<>(balances.internalAvailable(shrinking));
        Set<StockKey> inspectionKeys =
                new TreeSet<>(balances.internalKeys(inspectionShrinking, StockCondition.INSPECTION));
        Set<StockKey> lockKeys = new TreeSet<>(posting.deltas().keySet());
        lockKeys.addAll(internalKeys);
        lockKeys.addAll(inspectionKeys);
        Map<StockKey, Integer> current = balances.lock(lockKeys);
        Set<StockKey> decreasing = posting.decreasingKeys();
        labelled(() -> {
            posting.checkAvailable(current);
            if (businessDate.isBefore(today()) && !decreasing.isEmpty()) {
                posting.checkPastDates(current, records.laterDeltas(decreasing, businessDate), businessDate);
            }
        });
        balances.add(posting.deltas());
        Deferred deferred = DEFERRED.get();
        if (deferred != null) {
            deferred.owned.addAll(shrinking);
            deferred.issuing |= issuing && !shrinking.isEmpty();
            inspectionShrinking.forEach(o -> deferred.inspection.add(o.productId()));
            return;
        }
        if (!inspectionShrinking.isEmpty()) {
            Map<UUID, Integer> after = new HashMap<>();
            inspectionShrinking.forEach(o -> after.put(o.productId(), 0));
            Set<StockKey> counted = new HashSet<>(inspectionKeys);
            counted.addAll(internalPostingKeys(posting, inspectionShrinking, StockCondition.INSPECTION));
            for (StockKey key : counted) {
                int now = current.getOrDefault(key, 0) + posting.deltas().getOrDefault(key, 0);
                after.merge(key.productId(), now, Integer::sum);
            }
            PENDING_RECEIVED.set(after);
        }
        if (!shrinking.isEmpty()) {
            Map<OwnedProduct, Integer> after = new HashMap<>();
            shrinking.forEach(o -> after.put(o, 0));
            Set<StockKey> counted = new HashSet<>(internalKeys);
            counted.addAll(internalPostingKeys(posting, shrinking, StockCondition.AVAILABLE));
            for (StockKey key : counted) {
                int now = current.getOrDefault(key, 0) + posting.deltas().getOrDefault(key, 0);
                after.merge(owned(key), now, Integer::sum);
            }
            guard.checkCovered(after, issuing);
        }
    }

    /**
     * 이 처리로 자사 창고 {@code condition} 재고 합이 주는 제품·소유. 자사 창고 위치끼리 옮기기처럼 합이 그대로면 넣지 않는다.
     *
     * @param ownOnly 자사 소유만 본다(검수 대기 배정은 자사 소유, INV-81)
     */
    private Set<OwnedProduct> shrinkingInternal(StockPosting posting, StockCondition condition, boolean ownOnly) {
        Set<UUID> internal = balances.internalLocations(posting.deltas().keySet().stream()
                .filter(k -> k.condition() == condition)
                .map(StockKey::locationId)
                .collect(Collectors.toSet()));
        Map<OwnedProduct, Integer> net = new HashMap<>();
        posting.deltas().forEach((key, delta) -> {
            if (key.condition() == condition
                    && internal.contains(key.locationId())
                    && (!ownOnly || key.ownerType() == OwnerType.OWN)) {
                net.merge(owned(key), delta, Integer::sum);
            }
        });
        return net.entrySet().stream()
                .filter(e -> e.getValue() < 0)
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
    }

    /** 처리의 재고 키 중 그 제품·소유의 자사 창고 {@code condition} 재고 키(아직 행이 없던 키 포함). */
    private Set<StockKey> internalPostingKeys(StockPosting posting, Set<OwnedProduct> owned, StockCondition condition) {
        Set<StockKey> keys = posting.deltas().keySet().stream()
                .filter(k -> k.condition() == condition && owned.contains(owned(k)))
                .collect(Collectors.toSet());
        Set<UUID> internal = balances.internalLocations(
                keys.stream().map(StockKey::locationId).collect(Collectors.toSet()));
        keys.removeIf(k -> !internal.contains(k.locationId()));
        return keys;
    }

    private static OwnedProduct owned(StockKey key) {
        return new OwnedProduct(key.productId(), key.ownerType(), key.ownerPartnerId());
    }

    /** 처리 묶음을 저장한다. 처리 번호는 {@code ST-업무날짜-번호}. */
    StockTransaction start(TransactionType type, LocalDate businessDate, String requestId, String note, UUID actorId) {
        return transactions.save(posted(type, businessDate, requestId, note, actorId));
    }

    /** 업무 기록에서 만든 처리 묶음을 출처와 함께 저장한다. */
    StockTransaction start(
            TransactionType type,
            LocalDate businessDate,
            String requestId,
            String note,
            Consumer<StockTransaction> source,
            UUID actorId) {
        StockTransaction transaction = posted(type, businessDate, requestId, note, actorId);
        source.accept(transaction);
        return transactions.save(transaction);
    }

    /**
     * 승인 대기 묶음을 저장하고 바로 DB에 쓴다(요청 줄이 가리킨다). 처리 번호는 {@code ST-요청한날-번호}이고 승인해 날짜가 바뀌어도 그대로다.
     *
     * @param details 저장 전에 사유 등을 적는다
     */
    StockTransaction startDraft(
            TransactionType type,
            LocalDate businessDate,
            String requestId,
            String note,
            Consumer<StockTransaction> details,
            UUID actorId) {
        String number = "ST-%s-%06d".formatted(businessDate.format(NUMBER_DATE), transactions.nextNumber());
        StockTransaction transaction = StockTransaction.draft(type, number, businessDate, requestId, note, actorId);
        details.accept(transaction);
        return transactions.saveAndFlush(transaction);
    }

    /**
     * 재고를 바꾸지 않고 지금 수량으로 될지만 본다(승인 대기 요청을 받을 때). 현재 재고 행을 재고 키 순서로 잠그고 음수가 되면 {@code STOCK_INSUFFICIENT}.
     */
    void checkAvailable(StockPosting posting) {
        Map<StockKey, Integer> current =
                balances.lock(new TreeSet<>(posting.deltas().keySet()));
        labelled(() -> posting.checkAvailable(current));
    }

    /**
     * 재고 검사({@code STOCK_INSUFFICIENT}·{@code STOCK_NEGATIVE_ON_PAST_DATE})가 막으면 {@code details}에 제품·위치 이름을 더해 다시
     * 던진다. 키는 id뿐이라 여러 줄 처리에서 어느 재고가 모자란지 화면이 알려 주지 못한다.
     */
    private void labelled(Runnable check) {
        try {
            check.run();
        } catch (BusinessException e) {
            if (e.details() instanceof Map<?, ?> d
                    && d.get("productId") instanceof UUID product
                    && d.get("locationId") instanceof UUID location) {
                Map<String, Object> details = new LinkedHashMap<>();
                d.forEach((k, v) -> details.put(String.valueOf(k), v));
                details.putAll(records.stockKeyLabels(product, location));
                throw new BusinessException(e.errorCode(), e.getMessage(), e.invariant(), details);
            }
            throw e;
        }
    }

    private StockTransaction posted(
            TransactionType type, LocalDate businessDate, String requestId, String note, UUID actorId) {
        String number = "ST-%s-%06d".formatted(businessDate.format(NUMBER_DATE), transactions.nextNumber());
        return StockTransaction.posted(type, number, businessDate, requestId, note, actorId);
    }

    /** 원래 묶음을 취소하는 묶음을 원래 업무 날짜로 저장한다. 처리 번호는 {@code ST-업무날짜-번호}. */
    StockTransaction startReversal(StockTransaction original, String requestId, String reason, UUID actorId) {
        String number = "ST-%s-%06d".formatted(original.businessDate().format(NUMBER_DATE), transactions.nextNumber());
        return transactions.save(StockTransaction.reversalOf(original, number, requestId, reason, actorId));
    }

    /**
     * 원장 줄을 묶어 넣고 DB에 쓴다. 정상 재고에서 나가기만 하는(같은 묶음에서 정상 재고로 들어오지 않는) 장비에 활성 배정이 있으면 막는다
     * ({@link StockAllocations#checkEquipmentLeaving}). 장비 이력이 원장 줄을 가리키므로 이력보다 먼저 부른다. 줄이 진행 중·승인 대기 실사의 범위에 들면(실사 잠금 예외) 그 실사를
     * 맞춘다({@link CountRecount}).
     */
    List<LedgerEntry> write(List<LedgerEntry> lines) {
        StockAllocations guard = allocations.getIfAvailable();
        Deferred deferred = DEFERRED.get();
        if (deferred != null) {
            equipmentIds(lines, -1).forEach(id -> deferred.equipment.merge(id, -1, Integer::sum));
            equipmentIds(lines, 1).forEach(id -> deferred.equipment.merge(id, 1, Integer::sum));
        } else if (guard != null) {
            Set<UUID> leaving = equipmentIds(lines, -1);
            leaving.removeAll(equipmentIds(lines, 1));
            if (!leaving.isEmpty()) {
                guard.checkEquipmentLeaving(leaving);
            }
        }
        List<LedgerEntry> saved = entries.saveAllAndFlush(lines);
        recount.afterWrite(saved);
        if (!saved.isEmpty()) {
            LedgerEntry first = saved.getFirst();
            if (deferred != null) {
                deferred.transactionId = first.transactionId();
                deferred.actorId = first.createdBy();
            } else {
                Map<UUID, Integer> pending = PENDING_RECEIVED.get();
                PENDING_RECEIVED.remove();
                if (pending != null && guard != null) {
                    guard.releaseUncoveredReceived(pending, first.transactionId(), first.createdBy());
                }
            }
        }
        return saved;
    }

    /** 발주 입고의 예정 배정 전환(#88, {@link StockAllocations#convertReceipt}). 처리 묶음을 저장한 뒤·원장 줄을 쓰기 전에 부른다. */
    void convertReceipt(UUID transactionId, List<ReceivedStock> lines, UUID actorId) {
        if (!lines.isEmpty()) {
            allocations.ifAvailable(a -> a.convertReceipt(transactionId, lines, actorId));
        }
    }

    /** 검수 정상 판정의 검수 대기 배정 전환(#88, {@link StockAllocations#convertInspected}). 원장 줄을 쓰기 전에 부른다. */
    void convertInspected(UUID transactionId, Map<UUID, Integer> normalByProduct, UUID actorId) {
        if (!normalByProduct.isEmpty()) {
            allocations.ifAvailable(a -> a.convertInspected(transactionId, normalByProduct, actorId));
        }
    }

    /** 처리 취소의 전환·소진 되돌리기({@link StockAllocations#revertForReversal}). 재고 행을 잠그기 전에 부른다. */
    void revertAllocations(UUID transactionId, List<ReversedStock> reversed, UUID actorId) {
        allocations.ifAvailable(a -> a.revertForReversal(transactionId, reversed, actorId));
    }

    /**
     * 처리 정정(취소 + 다시 기록)·실사 조정(나가는 줄 + 들어오는 줄)처럼 여러 번 나눠 쓰는 한 처리는 중간 상태가 아니라 끝난 뒤 상태로 배정을 본다(INV-35·36).
     * {@code work} 안의 {@link #apply}·{@link #write}는 배정 검사를 미루고 잠금만 잡으며, 끝나면 그동안 줄어든 제품·소유의 자사 창고 정상 재고 합과 정상
     * 재고에서 나간 채로 끝난 장비를 한 번에 본다. 같은 트랜잭션·스레드에서만 부른다.
     */
    <T> T deferAllocationChecks(Supplier<T> work) {
        StockAllocations guard = allocations.getIfAvailable();
        if (guard == null || DEFERRED.get() != null) {
            return work.get();
        }
        Deferred deferred = new Deferred();
        DEFERRED.set(deferred);
        PENDING_RECEIVED.remove();
        T result;
        try {
            result = work.get();
        } finally {
            DEFERRED.remove();
        }
        if (!deferred.owned.isEmpty()) {
            Map<OwnedProduct, Integer> after = new HashMap<>();
            deferred.owned.forEach(o -> after.put(o, 0));
            balances.lock(new TreeSet<>(balances.internalAvailable(deferred.owned)))
                    .forEach((key, quantity) -> after.merge(owned(key), quantity, Integer::sum));
            guard.checkCovered(after, deferred.issuing);
        }
        Set<UUID> leaving = deferred.equipment.entrySet().stream()
                .filter(e -> e.getValue() < 0)
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
        if (!leaving.isEmpty()) {
            guard.checkEquipmentLeaving(leaving);
        }
        if (!deferred.inspection.isEmpty() && deferred.transactionId != null) {
            Map<UUID, Integer> after = new HashMap<>();
            deferred.inspection.forEach(p -> after.put(p, 0));
            List<OwnedProduct> own = deferred.inspection.stream()
                    .map(p -> new OwnedProduct(p, OwnerType.OWN, null))
                    .toList();
            balances.lock(new TreeSet<>(balances.internalKeys(own, StockCondition.INSPECTION)))
                    .forEach((key, quantity) -> after.merge(key.productId(), quantity, Integer::sum));
            guard.releaseUncoveredReceived(after, deferred.transactionId, deferred.actorId);
        }
        return result;
    }

    private static final ThreadLocal<Deferred> DEFERRED = new ThreadLocal<>();

    /**
     * {@link #apply}가 자사 창고 검수 대기 재고(자사 소유)를 줄였으면 제품마다 바뀐 뒤 수량. 이어서 부르는 {@link #write}가 처리 묶음·처리자와 함께
     * 검수 대기 배정을 맞춘다(INV-81). {@link #apply}마다 새로 정한다.
     */
    private static final ThreadLocal<Map<UUID, Integer>> PENDING_RECEIVED = new ThreadLocal<>();

    /**
     * 미룬 배정 검사: 줄어든 제품·소유, 장비마다 정상 재고 줄 수량 합(나감 −1, 들어옴 +1), 검수 대기 재고가 준 제품과 마지막으로 쓴 처리 묶음·처리자.
     */
    private static final class Deferred {
        private final Set<OwnedProduct> owned = new HashSet<>();
        private final Map<UUID, Integer> equipment = new HashMap<>();
        private final Set<UUID> inspection = new HashSet<>();
        private boolean issuing;
        private UUID transactionId;
        private UUID actorId;
    }

    /** 정상 재고 줄 중 수량이 {@code sign}(+1·−1)인 장비. */
    private static Set<UUID> equipmentIds(List<LedgerEntry> lines, int sign) {
        return lines.stream()
                .filter(l -> l.equipmentId() != null
                        && l.stockCondition() == StockCondition.AVAILABLE
                        && Integer.signum(l.quantityDelta()) == sign)
                .map(LedgerEntry::equipmentId)
                .collect(Collectors.toCollection(HashSet::new));
    }
}
