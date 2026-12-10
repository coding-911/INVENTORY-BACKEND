package kr.co.unipoint.asset.cost.application;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.cost.domain.Attribution;
import kr.co.unipoint.asset.cost.domain.CostChanges;
import kr.co.unipoint.asset.cost.domain.Currency;
import kr.co.unipoint.asset.cost.domain.CurrencyRepository;
import kr.co.unipoint.asset.cost.domain.OpeningCost;
import kr.co.unipoint.asset.cost.domain.OpeningCostBasis;
import kr.co.unipoint.asset.cost.domain.OpeningCosts;
import kr.co.unipoint.asset.cost.domain.PriceTerms;
import kr.co.unipoint.asset.inventory.api.PeriodClosings;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 초기 재고 단가 보기·넣기·고치기·비우기 (API 목록 "초기 재고 단가 넣기·고치기·비우기", #81·#103). 권한은 컨트롤러가 본다. */
@Service
public class OpeningCostService {

    static final String TARGET = "OPENING_COST";

    private static final Map<String, String> DEFAULTS = Map.of(
            "currency", Currency.KRW, "exchangeRate", "1", "attributionBasis", OpeningCostBasis.CUTOVER_DATE.name());

    private final OpeningCosts costs;
    private final CurrencyRepository currencies;
    private final PeriodClosings closings;
    private final CostChanges changes;
    private final OpeningCostQueries queries;

    OpeningCostService(
            OpeningCosts costs,
            CurrencyRepository currencies,
            PeriodClosings closings,
            CostChanges changes,
            OpeningCostQueries queries) {
        this.costs = costs;
        this.currencies = currencies;
        this.closings = closings;
        this.changes = changes;
        this.queries = queries;
    }

    @Transactional(readOnly = true)
    public Page<OpeningCostView> list(OpeningCostFilter filter, Pageable pageable) {
        return queries.findPage(filter, pageable);
    }

    /**
     * 보낸 원장 행의 단가를 넣거나 고치거나 비우고(행 삭제, #92), 바뀐 항목을 같은 트랜잭션에서 금액 변경 이력에 남긴다(#91, INV-83). 검사 순서: 단가를 넣을
     * 수 있는 초기 재고 원장 행이 아니거나(초기 재고로 반영, 자사 소유, 들어온 줄, 취소되지 않음) 같은 행 두 번 {@code VALIDATION_FAILED} → version 409 →
     * 값(통화·환율, 귀속일, 켜지 않은 통화) → 있던 단가를 바꾸거나 비우는데 사유가 없음 {@code VALIDATION_FAILED} → 귀속월 마감 {@code
     * PERIOD_CLOSED}(INV-85, 비어 있는 단가를 처음 넣는 것은 된다). 바꾼 행을 돌려준다.
     */
    @Transactional
    public List<OpeningCostView> change(List<OpeningCostChange> lines, String reason, UUID actorId) {
        Set<UUID> ids = new HashSet<>();
        lines.forEach(line -> ids.add(line.ledgerEntryId()));
        Map<UUID, LocalDate> entries = costs.lockOpeningEntries(ids);
        Set<UUID> seen = new HashSet<>();
        for (int i = 0; i < lines.size(); i++) {
            UUID entryId = lines.get(i).ledgerEntryId();
            if (!entries.containsKey(entryId)) {
                throw BusinessException.invalidField(
                        "lines[%d].ledgerEntryId".formatted(i), "NOT_OPENING", "단가를 넣을 수 있는 초기 재고 줄이 아닙니다");
            }
            if (!seen.add(entryId)) {
                throw BusinessException.invalidField(
                        "lines[%d].ledgerEntryId".formatted(i), "DUPLICATE", "같은 줄을 두 번 보냈습니다");
            }
        }
        Map<UUID, OpeningCost> current = costs.lockAll(ids);
        for (OpeningCostChange line : lines) {
            OpeningCost old = current.get(line.ledgerEntryId());
            boolean stale = old == null ? line.version() != null : !Objects.equals(line.version(), old.version());
            if (stale) {
                throw new BusinessException(ErrorCode.VERSION_CONFLICT);
            }
        }
        List<OpeningCost> next = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            next.add(toCost(lines.get(i), current.get(lines.get(i).ledgerEntryId()), "lines[%d].".formatted(i)));
        }
        List<Integer> changed = new ArrayList<>();
        boolean replacing = false;
        for (int i = 0; i < lines.size(); i++) {
            OpeningCost old = current.get(lines.get(i).ledgerEntryId());
            if (!Objects.equals(snapshot(old), snapshot(next.get(i)))) {
                changed.add(i);
                replacing |= old != null;
            }
        }
        if (replacing && (reason == null || reason.isBlank())) {
            throw BusinessException.invalidField("reason", "REQUIRED", "넣은 단가를 바꾸거나 비울 때는 사유를 넣어 주세요");
        }
        for (int i : changed) {
            UUID entryId = lines.get(i).ledgerEntryId();
            OpeningCost old = current.get(entryId);
            if (old == null) {
                continue;
            }
            LocalDate from = attributedOn(old, entries.get(entryId));
            if (closed(from)) {
                throw new BusinessException(
                        ErrorCode.PERIOD_CLOSED,
                        "귀속월이 마감된 단가는 바꾸거나 비울 수 없습니다",
                        "INV-85",
                        Map.of("ledgerEntryId", entryId));
            }
            OpeningCost cost = next.get(i);
            if (cost != null) {
                LocalDate to = attributedOn(cost, entries.get(entryId));
                if (!Objects.equals(from, to) && closed(to)) {
                    throw new BusinessException(
                            ErrorCode.PERIOD_CLOSED,
                            "마감된 달로 귀속을 옮길 수 없습니다",
                            "INV-85",
                            Map.of("ledgerEntryId", entryId));
                }
            }
        }

        CostChangeLog log = new CostChangeLog(TARGET, reason == null || reason.isBlank() ? null : reason, actorId);
        try {
            for (int i : changed) {
                UUID entryId = lines.get(i).ledgerEntryId();
                OpeningCost old = current.get(entryId);
                OpeningCost cost = next.get(i);
                if (cost == null) {
                    costs.delete(entryId);
                } else if (old == null) {
                    costs.insert(cost, actorId);
                } else if (!costs.update(cost, actorId)) {
                    throw new BusinessException(ErrorCode.VERSION_CONFLICT);
                }
                log.diff(entryId, snapshot(old), snapshot(cost), DEFAULTS);
            }
        } catch (DataIntegrityViolationException e) {
            // 단가가 없던 줄에 다른 요청이 먼저 넣었다.
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
        changes.saveAll(log.entries());
        return queries.findByIds(
                lines.stream().map(OpeningCostChange::ledgerEntryId).toList());
    }

    private OpeningCost toCost(OpeningCostChange line, OpeningCost old, String field) {
        if (line.unitCost() == null) {
            return null;
        }
        PriceTerms terms =
                PriceTerms.of(line.unitCost(), line.currency(), line.exchangeRate(), line.exchangeRateDate(), field);
        OpeningCostBasis basis =
                line.attributionBasis() == null ? OpeningCostBasis.CUTOVER_DATE : line.attributionBasis();
        Attribution.check(basis == OpeningCostBasis.MANUAL, line.attributionDate(), field);
        if (!terms.krwCurrency() && (old == null || !old.terms().currency().equals(terms.currency()))) {
            boolean active =
                    currencies.findById(terms.currency()).map(Currency::active).orElse(false);
            if (!active) {
                throw new BusinessException(ErrorCode.CURRENCY_INACTIVE);
            }
        }
        String note = line.note() == null || line.note().isBlank()
                ? null
                : line.note().strip();
        return new OpeningCost(
                line.ledgerEntryId(), terms, note, basis, line.attributionDate(), old == null ? 0 : old.version());
    }

    private boolean closed(LocalDate date) {
        return closings.lockClosed(YearMonth.from(date));
    }

    private static LocalDate attributedOn(OpeningCost cost, LocalDate businessDate) {
        return cost.basis() == OpeningCostBasis.MANUAL ? cost.attributionDate() : businessDate;
    }

    private static Map<String, String> snapshot(OpeningCost cost) {
        if (cost == null) {
            return null;
        }
        Map<String, String> values = new LinkedHashMap<>();
        values.put("unitCost", CostChangeLog.plain(cost.terms().amount()));
        values.put("currency", cost.terms().currency());
        values.put("exchangeRate", CostChangeLog.plain(cost.terms().exchangeRate()));
        values.put("exchangeRateDate", CostChangeLog.text(cost.terms().exchangeRateDate()));
        values.put("note", cost.note());
        values.put("attributionBasis", cost.basis().name());
        values.put("attributionDate", CostChangeLog.text(cost.attributionDate()));
        return values;
    }
}
