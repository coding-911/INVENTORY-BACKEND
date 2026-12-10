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
import kr.co.unipoint.asset.cost.domain.LinePrice;
import kr.co.unipoint.asset.cost.domain.LinePriceBasis;
import kr.co.unipoint.asset.cost.domain.LinePrices;
import kr.co.unipoint.asset.cost.domain.PriceTerms;
import kr.co.unipoint.asset.inventory.api.PeriodClosings;
import kr.co.unipoint.asset.project.api.ProjectLookup;
import kr.co.unipoint.asset.project.api.ProjectLookup.PricingDocument;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 거래 문서 품목 단가 보기·넣기·고치기·비우기 (API 목록 "거래 문서 품목 단가 넣기·고치기·비우기", #73·#103). 권한은 컨트롤러가 본다. */
@Service
public class LinePriceService {

    static final String TARGET = "LINE_PRICE";

    private static final Map<String, String> DEFAULTS = Map.of(
            "currency", Currency.KRW, "exchangeRate", "1", "attributionBasis", LinePriceBasis.DOCUMENT_DATE.name());

    private final ProjectLookup projects;
    private final LinePrices prices;
    private final CurrencyRepository currencies;
    private final PeriodClosings closings;
    private final CostChanges changes;
    private final LinePriceQueries queries;

    LinePriceService(
            ProjectLookup projects,
            LinePrices prices,
            CurrencyRepository currencies,
            PeriodClosings closings,
            CostChanges changes,
            LinePriceQueries queries) {
        this.projects = projects;
        this.prices = prices;
        this.currencies = currencies;
        this.closings = closings;
        this.changes = changes;
        this.queries = queries;
    }

    /** 없거나 삭제된 문서면 404. */
    @Transactional(readOnly = true)
    public TradeDocumentPricesView get(UUID documentId) {
        return queries.findDocument(documentId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    /**
     * 보낸 품목의 단가를 넣거나 고치거나 비우고(행 삭제, #92), 바뀐 항목을 같은 트랜잭션에서 금액 변경 이력에 남긴다(#91, INV-83). 재고·수량은 바뀌지 않는다.
     * 검사 순서: 없거나 삭제된 문서 404 → 취소된 문서 400 {@code TRADE_DOCUMENT_STATE_INVALID}(INV-67) → 이 문서의 품목이 아니거나 같은 품목 두 번
     * {@code VALIDATION_FAILED} → version 409 → 값(통화·환율 {@code EXCHANGE_RATE_INVALID}·{@code VALIDATION_FAILED}, 귀속일, 켜지
     * 않은 통화 {@code CURRENCY_INACTIVE}) → 확정·완료 문서에서 있던 단가를 바꾸거나 비우는데 사유가 없음 {@code VALIDATION_FAILED} → 귀속월
     * 마감 {@code PERIOD_CLOSED}(INV-85): 있던 단가의 귀속월이 마감됐거나, 귀속을 마감된 달로 옮김. 비어 있는 단가를 처음 넣는 것은 마감된 달에도 된다.
     */
    @Transactional
    public TradeDocumentPricesView change(UUID documentId, List<LinePriceChange> lines, String reason, UUID actorId) {
        PricingDocument document =
                projects.lockForPricing(documentId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if ("CANCELLED".equals(document.status())) {
            throw new BusinessException(
                    ErrorCode.TRADE_DOCUMENT_STATE_INVALID, "취소된 문서의 단가는 바꿀 수 없습니다", "INV-67", null);
        }
        Set<UUID> documentLines = Set.copyOf(document.lineIds());
        Set<UUID> seen = new HashSet<>();
        for (int i = 0; i < lines.size(); i++) {
            UUID lineId = lines.get(i).tradeLineId();
            if (!documentLines.contains(lineId)) {
                throw BusinessException.invalidField(
                        "lines[%d].tradeLineId".formatted(i), "NOT_IN_DOCUMENT", "이 문서의 품목이 아닙니다");
            }
            if (!seen.add(lineId)) {
                throw BusinessException.invalidField(
                        "lines[%d].tradeLineId".formatted(i), "DUPLICATE", "같은 품목을 두 번 보냈습니다");
            }
        }
        Map<UUID, LinePrice> current = prices.lockAll(seen);
        for (LinePriceChange line : lines) {
            LinePrice old = current.get(line.tradeLineId());
            boolean stale = old == null ? line.version() != null : !Objects.equals(line.version(), old.version());
            if (stale) {
                throw new BusinessException(ErrorCode.VERSION_CONFLICT);
            }
        }
        List<LinePrice> next = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            next.add(toPrice(lines.get(i), current.get(lines.get(i).tradeLineId()), "lines[%d].".formatted(i)));
        }

        List<Integer> changed = new ArrayList<>();
        boolean replacing = false;
        for (int i = 0; i < lines.size(); i++) {
            LinePrice old = current.get(lines.get(i).tradeLineId());
            if (!Objects.equals(snapshot(old), snapshot(next.get(i)))) {
                changed.add(i);
                replacing |= old != null;
            }
        }
        if (replacing && !"DRAFT".equals(document.status()) && (reason == null || reason.isBlank())) {
            throw BusinessException.invalidField("reason", "REQUIRED", "확정·완료 문서의 단가를 바꾸거나 비울 때는 사유를 넣어 주세요");
        }
        checkPeriods(document, changed, lines, current, next);

        CostChangeLog log = new CostChangeLog(TARGET, reason == null || reason.isBlank() ? null : reason, actorId);
        try {
            for (int i : changed) {
                UUID lineId = lines.get(i).tradeLineId();
                LinePrice old = current.get(lineId);
                LinePrice price = next.get(i);
                if (price == null) {
                    prices.delete(lineId);
                } else if (old == null) {
                    prices.insert(price, actorId);
                } else if (!prices.update(price, actorId)) {
                    throw new BusinessException(ErrorCode.VERSION_CONFLICT);
                }
                log.diff(lineId, snapshot(old), snapshot(price), DEFAULTS);
            }
        } catch (DataIntegrityViolationException e) {
            // 단가가 없던 품목에 다른 요청이 먼저 넣었다.
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
        changes.saveAll(log.entries());
        return get(documentId);
    }

    private LinePrice toPrice(LinePriceChange line, LinePrice old, String field) {
        if (line.unitPrice() == null) {
            return null;
        }
        PriceTerms terms =
                PriceTerms.of(line.unitPrice(), line.currency(), line.exchangeRate(), line.exchangeRateDate(), field);
        LinePriceBasis basis = line.attributionBasis() == null ? LinePriceBasis.DOCUMENT_DATE : line.attributionBasis();
        Attribution.check(basis == LinePriceBasis.MANUAL, line.attributionDate(), field);
        if (!terms.krwCurrency() && (old == null || !old.terms().currency().equals(terms.currency()))) {
            boolean active =
                    currencies.findById(terms.currency()).map(Currency::active).orElse(false);
            if (!active) {
                throw new BusinessException(ErrorCode.CURRENCY_INACTIVE);
            }
        }
        return new LinePrice(
                line.tradeLineId(),
                terms,
                line.taxType(),
                basis,
                line.attributionDate(),
                old == null ? 0 : old.version());
    }

    /** 있던 단가의 귀속월이 마감됐거나, 귀속을 다른 달로 옮기는데 새 달이 마감됐으면 400 {@code PERIOD_CLOSED}. 본 달은 공유 잠금한다. */
    private void checkPeriods(
            PricingDocument document,
            List<Integer> changed,
            List<LinePriceChange> lines,
            Map<UUID, LinePrice> current,
            List<LinePrice> next) {
        Set<UUID> needFulfilled = new HashSet<>();
        for (int i : changed) {
            LinePrice old = current.get(lines.get(i).tradeLineId());
            if (old != null
                    && (old.basis() == LinePriceBasis.FULFILLED_DATE
                            || (next.get(i) != null && next.get(i).basis() == LinePriceBasis.FULFILLED_DATE))) {
                needFulfilled.add(old.tradeLineId());
            }
        }
        Map<UUID, LocalDate> fulfilled = prices.lastFulfilled(needFulfilled);
        for (int i : changed) {
            UUID lineId = lines.get(i).tradeLineId();
            LinePrice old = current.get(lineId);
            if (old == null) {
                continue;
            }
            LocalDate from = attributedOn(old, document.documentDate(), fulfilled.get(lineId));
            if (closed(from)) {
                throw new BusinessException(
                        ErrorCode.PERIOD_CLOSED,
                        "귀속월이 마감된 단가는 바꾸거나 비울 수 없습니다",
                        "INV-85",
                        Map.of("tradeLineId", lineId));
            }
            LinePrice price = next.get(i);
            if (price != null) {
                LocalDate to = attributedOn(price, document.documentDate(), fulfilled.get(lineId));
                if (!Objects.equals(from, to) && closed(to)) {
                    throw new BusinessException(
                            ErrorCode.PERIOD_CLOSED, "마감된 달로 귀속을 옮길 수 없습니다", "INV-85", Map.of("tradeLineId", lineId));
                }
            }
        }
    }

    private boolean closed(LocalDate date) {
        return date != null && closings.lockClosed(YearMonth.from(date));
    }

    static LocalDate attributedOn(LinePrice price, LocalDate documentDate, LocalDate fulfilledOn) {
        return switch (price.basis()) {
            case DOCUMENT_DATE -> documentDate;
            case FULFILLED_DATE -> fulfilledOn;
            case MANUAL -> price.attributionDate();
        };
    }

    /** 이력에 남기는 항목. 단가가 없으면 null. */
    private static Map<String, String> snapshot(LinePrice price) {
        if (price == null) {
            return null;
        }
        Map<String, String> values = new LinkedHashMap<>();
        values.put("unitPrice", CostChangeLog.plain(price.terms().amount()));
        values.put("currency", price.terms().currency());
        values.put("exchangeRate", CostChangeLog.plain(price.terms().exchangeRate()));
        values.put("exchangeRateDate", CostChangeLog.text(price.terms().exchangeRateDate()));
        values.put("taxType", CostChangeLog.text(price.taxType()));
        values.put("attributionBasis", price.basis().name());
        values.put("attributionDate", CostChangeLog.text(price.attributionDate()));
        return values;
    }
}
