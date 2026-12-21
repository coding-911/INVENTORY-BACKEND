package kr.co.unipoint.asset.inventory.application;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.admin.api.IntegrityChecks;
import kr.co.unipoint.asset.admin.api.IntegrityChecks.RunResult;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.PeriodClosed;
import kr.co.unipoint.asset.inventory.application.PeriodClosingQueries.Row;
import kr.co.unipoint.asset.inventory.application.Refs.UserRef;
import kr.co.unipoint.asset.inventory.domain.ClosingRecords;
import kr.co.unipoint.asset.inventory.domain.InventoryRecords;
import kr.co.unipoint.asset.inventory.domain.PeriodClosing;
import kr.co.unipoint.asset.inventory.domain.PeriodClosingEvent;
import kr.co.unipoint.asset.inventory.domain.PeriodClosingEventRepository;
import kr.co.unipoint.asset.inventory.domain.PeriodClosingRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 월 마감 (재고 원장 처리 규칙 9.3, #17·#57·#84·#103, INV-45~47·78). 기준일이 속한 달부터 끝난 달을 하나씩 앞 달부터 마감하고, 해제는 뒤 달부터 한다. 첫
 * 마감(#57)도 같은 방법으로 기준일이 속한 달부터 차례로 마감한다.
 */
@Service
public class PeriodClosingService {

    private static final String CLOSED = "CLOSED";

    private final Clock clock;
    private final PeriodClosingRepository closings;
    private final PeriodClosingEventRepository events;
    private final ClosingRecords records;
    private final InventoryRecords inventoryRecords;
    private final PeriodClosingQueries queries;
    private final IntegrityChecks integrity;
    private final ApplicationEventPublisher publisher;

    PeriodClosingService(
            Clock clock,
            PeriodClosingRepository closings,
            PeriodClosingEventRepository events,
            ClosingRecords records,
            InventoryRecords inventoryRecords,
            PeriodClosingQueries queries,
            IntegrityChecks integrity,
            ApplicationEventPublisher publisher) {
        this.clock = clock;
        this.closings = closings;
        this.events = events;
        this.records = records;
        this.inventoryRecords = inventoryRecords;
        this.queries = queries;
        this.integrity = integrity;
        this.publisher = publisher;
    }

    /**
     * 기준일이 속한 달부터 이번 달까지, 최근 달부터 한 페이지. 기준일을 정하지 않았으면 달 목록이 비어 있다. 달은 저장된 행이 아니라
     * 기준일과 오늘로 정해지므로 그 범위에서 페이지를 자른다(정렬은 받지 않는다).
     */
    @Transactional(readOnly = true)
    public PeriodClosingOverview list(Pageable pageable) {
        Optional<LocalDate> cutover = queries.cutoverDate();
        long openIntegrity = integrity.openCount();
        if (cutover.isEmpty()) {
            return new PeriodClosingOverview(null, openIntegrity, Page.empty(pageable));
        }
        YearMonth first = YearMonth.from(cutover.get());
        YearMonth current = YearMonth.now(clock);
        long total = Math.max(0, ChronoUnit.MONTHS.between(first, current) + 1);
        Map<String, Row> rows = rowsByPeriod();
        Map<String, List<String>> counts = unfinishedCountsByPeriod();
        List<PeriodClosingSummary> items = new ArrayList<>();
        long end = Math.min(total, pageable.getOffset() + pageable.getPageSize());
        for (long i = pageable.getOffset(); i < end; i++) {
            YearMonth m = current.minusMonths(i);
            PeriodState state = state(m, first, current, rows);
            items.add(new PeriodClosingSummary(
                    m.toString(),
                    state.status(),
                    state.closedAt(),
                    state.closedBy(),
                    state.snapshotVersion(),
                    state.closable(),
                    state.reopenable(),
                    counts.getOrDefault(m.toString(), List.of()).size()));
        }
        return new PeriodClosingOverview(cutover.get(), openIntegrity, new PageImpl<>(items, pageable, total));
    }

    /** 한 달의 마감 상태와 이력·끝나지 않은 실사. 기준일이 속한 달부터 이번 달까지가 아니면 404. */
    @Transactional(readOnly = true)
    public PeriodClosingView get(YearMonth period) {
        YearMonth first = queries.cutoverDate()
                .map(YearMonth::from)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        YearMonth current = YearMonth.now(clock);
        if (period.isBefore(first) || period.isAfter(current)) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        String key = period.toString();
        PeriodState state = state(period, first, current, rowsByPeriod());
        return new PeriodClosingView(
                key,
                state.status(),
                state.closedAt(),
                state.closedBy(),
                state.snapshotVersion(),
                state.closable(),
                state.reopenable(),
                unfinishedCountsByPeriod().getOrDefault(key, List.of()),
                queries.events(key));
    }

    private Map<String, Row> rowsByPeriod() {
        return queries.rows().stream().collect(Collectors.toMap(Row::period, Function.identity()));
    }

    private Map<String, List<String>> unfinishedCountsByPeriod() {
        return queries.unfinishedCounts().stream()
                .collect(Collectors.groupingBy(
                        c -> YearMonth.from(c.baseDate()).toString(),
                        Collectors.mapping(PeriodClosingQueries.UnfinishedCount::countNo, Collectors.toList())));
    }

    /** 마감은 끝난 달을 앞 달부터, 해제는 뒤 달부터 하나씩. */
    private static PeriodState state(YearMonth m, YearMonth first, YearMonth current, Map<String, Row> rows) {
        Row row = rows.get(m.toString());
        boolean closed = row != null && CLOSED.equals(row.status());
        boolean previousClosed =
                m.equals(first) || isClosed(rows.get(m.minusMonths(1).toString()));
        boolean nextClosed = isClosed(rows.get(m.plusMonths(1).toString()));
        return new PeriodState(
                closed ? CLOSED : "OPEN",
                closed ? row.closedAt() : null,
                closed ? row.closedBy() : null,
                row == null ? 0 : row.snapshotVersion(),
                !closed && m.isBefore(current) && previousClosed,
                closed && !nextClosed);
    }

    private record PeriodState(
            String status,
            OffsetDateTime closedAt,
            UserRef closedBy,
            int snapshotVersion,
            boolean closable,
            boolean reopenable) {}

    /**
     * 그달 말일까지의 원장 합계를 스냅샷으로 남기고 그달 날짜의 처리·취소를 막는다(INV-46·47). 수량과 금액을 함께 잠근다(#103). 스냅샷을 만든 뒤
     * {@link PeriodClosed}를 알려 cost가 그달 말일 평가액을 저장한다.
     *
     * <p>검사 순서: 기준일(안 정함·기준일이 속한 달보다 앞) → 끝난 달인지 → 이미 마감됨({@code PERIOD_STATE_INVALID}, {@code details.reason}) → 앞 달이
     * 열림({@code PERIOD_ORDER}) → 끝나지 않은 실사({@code PERIOD_STOCK_COUNT_OPEN}, {@code details.countNos}) → 정합성 점검을 다시 돌려 해결 안 된
     * 결과({@code PERIOD_INTEGRITY_OPEN}, {@code details.openCount}, INV-78). 점검 결과·알림은 마감이 막혀도 남는다.
     */
    @Transactional
    public void close(YearMonth period, UUID actorId) {
        records.lockClosingOrder();
        YearMonth first = cutoverMonth();
        if (period.isBefore(first)) {
            throw state("BEFORE_CUTOVER", "기준일이 속한 달(" + first + ")부터 마감합니다");
        }
        if (!period.isBefore(YearMonth.now(clock))) {
            throw state("NOT_ENDED", "끝난 달만 마감할 수 있습니다");
        }
        PeriodClosing closing = closings.findForUpdate(period.toString()).orElseGet(() -> PeriodClosing.open(period));
        if (closing.closed()) {
            throw state("ALREADY_CLOSED", "이미 마감된 달입니다");
        }
        YearMonth previous = period.minusMonths(1);
        // 앞 달은 잠그지 않는다(마감·해제 순서 잠금이 해제를 막는다). 잠그면 오류 조정(이번 달 공유 잠금 → 앞 달 행 공유 잠금)과 엇갈려 교착된다
        if (period.isAfter(first) && !records.isClosed(previous)) {
            throw new BusinessException(
                    ErrorCode.PERIOD_ORDER,
                    "앞 달(" + previous + ")을 먼저 마감해 주세요",
                    null,
                    Map.of("period", previous.toString()));
        }
        // 지난 기준일로는 실사를 새로 준비할 수 없으므로 여기서 본 뒤 끝나지 않은 실사가 늘지 않는다
        List<String> counts = records.unfinishedCountNumbers(period.atEndOfMonth());
        if (!counts.isEmpty()) {
            throw new BusinessException(ErrorCode.PERIOD_STOCK_COUNT_OPEN, null, "INV-49", Map.of("countNos", counts));
        }
        RunResult check = integrity.run();
        if (check.openCount() > 0) {
            throw new BusinessException(
                    ErrorCode.PERIOD_INTEGRITY_OPEN, null, "INV-78", Map.of("openCount", check.openCount()));
        }
        // 그달 날짜로 진행 중인 처리가 끝나기를 기다린 뒤 스냅샷을 만든다
        records.lockForClosing(period);
        int version = closing.close(actorId);
        closings.saveAndFlush(closing);
        records.saveSnapshot(period, version);
        publisher.publishEvent(new PeriodClosed(period, version));
        events.saveAndFlush(PeriodClosingEvent.close(period, actorId));
    }

    /**
     * 마감을 푼다(#17). 이전 스냅샷은 남기고 다시 마감하면 새 버전을 만든다. 검사 순서: 마감되지 않은 달({@code PERIOD_STATE_INVALID}) → 뒤 달이
     * 마감됨({@code PERIOD_ORDER}).
     *
     * @param reason 비어 있지 않음
     */
    @Transactional
    public void reopen(YearMonth period, String reason, UUID actorId) {
        records.lockClosingOrder();
        PeriodClosing closing = closings.findForUpdate(period.toString())
                .filter(PeriodClosing::closed)
                .orElseThrow(() -> state("NOT_CLOSED", "마감되지 않은 달입니다"));
        if (records.anyClosedAfter(period)) {
            throw new BusinessException(ErrorCode.PERIOD_ORDER, "뒤 달부터 해제해 주세요", null, null);
        }
        closing.reopen();
        closings.saveAndFlush(closing);
        events.saveAndFlush(PeriodClosingEvent.reopen(period, reason, actorId));
    }

    private YearMonth cutoverMonth() {
        return inventoryRecords
                .lockCutoverDate()
                .map(YearMonth::from)
                .orElseThrow(() -> state("CUTOVER_NOT_SET", "기준일을 먼저 정해 주세요"));
    }

    private static boolean isClosed(Row row) {
        return row != null && CLOSED.equals(row.status());
    }

    private static BusinessException state(String reason, String message) {
        return new BusinessException(ErrorCode.PERIOD_STATE_INVALID, message, null, Map.of("reason", reason));
    }
}
