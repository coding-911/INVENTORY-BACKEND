package kr.co.unipoint.asset.cost.application;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.cost.domain.Attribution;
import kr.co.unipoint.asset.cost.domain.CostChanges;
import kr.co.unipoint.asset.cost.domain.Currency;
import kr.co.unipoint.asset.cost.domain.CurrencyRepository;
import kr.co.unipoint.asset.cost.domain.ExtraCost;
import kr.co.unipoint.asset.cost.domain.ExtraCostBasis;
import kr.co.unipoint.asset.cost.domain.ExtraCostType;
import kr.co.unipoint.asset.cost.domain.ExtraCosts;
import kr.co.unipoint.asset.cost.domain.PriceTerms;
import kr.co.unipoint.asset.inventory.api.PeriodClosings;
import kr.co.unipoint.asset.project.api.ProjectLookup;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 부대비용 (API 목록 "부대비용 목록·넣기·상세·고치기·삭제", #91·#103). 권한은 컨트롤러가 본다. */
@Service
public class ExtraCostService {

    static final String TARGET = "EXTRA_COST";

    private static final Map<String, String> DEFAULTS =
            Map.of("currency", Currency.KRW, "exchangeRate", "1", "attributionBasis", ExtraCostBasis.COST_DATE.name());

    private final ExtraCosts costs;
    private final CurrencyRepository currencies;
    private final PeriodClosings closings;
    private final ProjectLookup projects;
    private final CostChanges changes;
    private final ExtraCostQueries queries;
    private final Clock clock;

    ExtraCostService(
            ExtraCosts costs,
            CurrencyRepository currencies,
            PeriodClosings closings,
            ProjectLookup projects,
            CostChanges changes,
            ExtraCostQueries queries,
            Clock clock) {
        this.costs = costs;
        this.currencies = currencies;
        this.closings = closings;
        this.projects = projects;
        this.changes = changes;
        this.queries = queries;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public ExtraCostQueries.ExtraCostPage list(ExtraCostFilter filter, Pageable pageable) {
        return queries.findPage(filter, pageable);
    }

    /** 삭제된 비용은 404. */
    @Transactional(readOnly = true)
    public ExtraCostView get(UUID id) {
        return queries.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    /**
     * 넣는다. 검사 순서: 없거나 삭제된 프로젝트 → 값(비용 발생일이 미래, 통화·환율·소수 자리, 귀속일, 같은 프로젝트의 거래 문서, 대차 문서, 대여료인데 차입 문서가
     * 아님 {@code RENTAL_LOAN_REQUIRED}) → 귀속월 마감 {@code PERIOD_CLOSED}. 넣은 항목을 금액 변경 이력에 남긴다(#91).
     */
    @Transactional
    public ExtraCostView create(UUID projectId, ExtraCostInput input, UUID actorId) {
        if (!projects.lockExists(projectId)) {
            throw BusinessException.invalidField("projectId", "NOT_FOUND", "없거나 삭제된 프로젝트입니다");
        }
        ExtraCost cost = toCost(null, projectId, input);
        if (closed(cost.attributedOn())) {
            throw closedError("마감된 달로 귀속되는 비용은 넣을 수 없습니다", null);
        }
        UUID id = costs.insert(cost, actorId);
        CostChangeLog log = new CostChangeLog(TARGET, null, actorId);
        log.diff(id, null, snapshot(cost), DEFAULTS);
        changes.saveAll(log.entries());
        return get(id);
    }

    /**
     * 값 전체를 바꾼다. 검사 순서: 없거나 삭제됨 404 → version 409 → 값({@link #create}와 같음) → 사유 없음 → 귀속월 마감(있던 귀속월이 마감됐거나 마감된
     * 달로 옮김). 바뀐 것이 없으면 그대로 돌려준다.
     */
    @Transactional
    public ExtraCostView update(UUID id, ExtraCostInput input, int version, String reason, UUID actorId) {
        ExtraCost old = costs.lock(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (old.version() != version) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
        ExtraCost cost = toCost(old, old.projectId(), input);
        if (Objects.equals(snapshot(old), snapshot(cost))) {
            return get(id);
        }
        requireReason(reason, "넣은 비용을 고칠 때는 사유를 넣어 주세요");
        if (closed(old.attributedOn())) {
            throw closedError("귀속월이 마감된 비용은 고치거나 지울 수 없습니다", id);
        }
        if (!old.attributedOn().equals(cost.attributedOn()) && closed(cost.attributedOn())) {
            throw closedError("마감된 달로 귀속을 옮길 수 없습니다", id);
        }
        if (!costs.update(cost, actorId)) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
        CostChangeLog log = new CostChangeLog(TARGET, reason.strip(), actorId);
        log.diff(id, snapshot(old), snapshot(cost), DEFAULTS);
        changes.saveAll(log.entries());
        return get(id);
    }

    /** 소프트 삭제한다(#92). 검사 순서: 없거나 삭제됨 404 → version 409 → 사유 없음 → 귀속월 마감. 지운 항목을 사유와 함께 이력에 남긴다. */
    @Transactional
    public void delete(UUID id, int version, String reason, UUID actorId) {
        ExtraCost old = costs.lock(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (old.version() != version) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
        requireReason(reason, "비용을 지울 때는 사유를 넣어 주세요");
        if (closed(old.attributedOn())) {
            throw closedError("귀속월이 마감된 비용은 고치거나 지울 수 없습니다", id);
        }
        if (!costs.delete(id, version, actorId)) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
        CostChangeLog log = new CostChangeLog(TARGET, reason.strip(), actorId);
        log.diff(id, snapshot(old), null, DEFAULTS);
        changes.saveAll(log.entries());
    }

    private ExtraCost toCost(ExtraCost old, UUID projectId, ExtraCostInput input) {
        if (input.costDate().isAfter(LocalDate.now(clock))) {
            throw BusinessException.invalidField("costDate", "FUTURE", "비용 발생일은 오늘까지 넣습니다");
        }
        PriceTerms terms = AmountTerms.of(
                currencies,
                input.amount(),
                input.currency(),
                input.exchangeRate(),
                input.exchangeRateDate(),
                old == null ? null : old.terms().currency());
        ExtraCostBasis basis = input.attributionBasis() == null ? ExtraCostBasis.COST_DATE : input.attributionBasis();
        Attribution.check(basis == ExtraCostBasis.MANUAL, input.attributionDate(), "");
        if (input.tradeDocumentId() != null) {
            ProjectLookup.DocumentRef document = projects.findDocument(input.tradeDocumentId())
                    .orElseThrow(
                            () -> BusinessException.invalidField("tradeDocumentId", "NOT_FOUND", "없거나 삭제된 거래 문서입니다"));
            if (!document.projectId().equals(projectId)) {
                throw BusinessException.invalidField("tradeDocumentId", "OTHER_PROJECT", "이 프로젝트의 거래 문서만 고릅니다");
            }
        }
        String direction = null;
        if (input.loanDocumentId() != null) {
            direction = costs.lockLoanDirection(input.loanDocumentId())
                    .orElseThrow(
                            () -> BusinessException.invalidField("loanDocumentId", "NOT_FOUND", "없거나 삭제된 대차 문서입니다"));
        }
        if (input.costType() == ExtraCostType.RENTAL && !"IN".equals(direction)) {
            throw new BusinessException(ErrorCode.RENTAL_LOAN_REQUIRED);
        }
        String note = input.note() == null || input.note().isBlank()
                ? null
                : input.note().strip();
        return new ExtraCost(
                old == null ? null : old.id(),
                projectId,
                input.costType(),
                terms,
                input.costDate(),
                input.tradeDocumentId(),
                input.loanDocumentId(),
                note,
                basis,
                input.attributionDate(),
                old == null ? 0 : old.version());
    }

    private boolean closed(LocalDate date) {
        return closings.lockClosed(YearMonth.from(date));
    }

    private static BusinessException closedError(String message, UUID id) {
        return new BusinessException(
                ErrorCode.PERIOD_CLOSED, message, "INV-85", id == null ? null : Map.of("extraCostId", id));
    }

    static void requireReason(String reason, String message) {
        if (reason == null || reason.isBlank()) {
            throw BusinessException.invalidField("reason", "REQUIRED", message);
        }
    }

    private static Map<String, String> snapshot(ExtraCost cost) {
        if (cost == null) {
            return null;
        }
        Map<String, String> values = new LinkedHashMap<>();
        values.put("costType", cost.costType().name());
        values.put("amount", CostChangeLog.plain(cost.terms().amount()));
        values.put("currency", cost.terms().currency());
        values.put("exchangeRate", CostChangeLog.plain(cost.terms().exchangeRate()));
        values.put("exchangeRateDate", CostChangeLog.text(cost.terms().exchangeRateDate()));
        values.put("costDate", CostChangeLog.text(cost.costDate()));
        values.put("tradeDocumentId", CostChangeLog.text(cost.tradeDocumentId()));
        values.put("loanDocumentId", CostChangeLog.text(cost.loanDocumentId()));
        values.put("note", cost.note());
        values.put("attributionBasis", cost.basis().name());
        values.put("attributionDate", CostChangeLog.text(cost.attributionDate()));
        return values;
    }
}
