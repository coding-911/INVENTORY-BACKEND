package kr.co.unipoint.asset.inventory.application;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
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

    StockLedger(
            Clock clock,
            InventoryRecords records,
            ClosingRecords closings,
            StockBalances balances,
            StockTransactionRepository transactions,
            LedgerEntryRepository entries,
            CountRecount recount) {
        this.clock = clock;
        this.records = records;
        this.closings = closings;
        this.balances = balances;
        this.transactions = transactions;
        this.entries = entries;
        this.recount = recount;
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

    /**
     * 현재 재고 행을 재고 키 순서로 잠그고(없으면 0으로 만듦), 바뀐 뒤 음수가 되지 않는지(INV-03), 지난 날짜면 그날부터 오늘까지 날마다 음수가 되지 않는지(INV-14)
     * 본 뒤 더한다.
     */
    void apply(StockPosting posting, LocalDate businessDate) {
        Map<StockKey, Integer> current = balances.lock(posting.deltas().keySet());
        posting.checkAvailable(current);
        Set<StockKey> decreasing = posting.decreasingKeys();
        if (businessDate.isBefore(today()) && !decreasing.isEmpty()) {
            posting.checkPastDates(current, records.laterDeltas(decreasing, businessDate), businessDate);
        }
        balances.add(posting.deltas());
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
     * 원장 줄을 묶어 넣고 DB에 쓴다. 장비 이력이 원장 줄을 가리키므로 이력보다 먼저 부른다. 줄이 진행 중·승인 대기 실사의 범위에 들면(실사 잠금 예외) 그 실사를
     * 맞춘다({@link CountRecount}).
     */
    List<LedgerEntry> write(List<LedgerEntry> lines) {
        List<LedgerEntry> saved = entries.saveAllAndFlush(lines);
        recount.afterWrite(saved);
        return saved;
    }
}
