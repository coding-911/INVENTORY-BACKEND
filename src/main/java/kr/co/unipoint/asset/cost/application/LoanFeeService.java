package kr.co.unipoint.asset.cost.application;

import java.math.BigDecimal;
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
import kr.co.unipoint.asset.cost.domain.LoanFee;
import kr.co.unipoint.asset.cost.domain.LoanFeeBasis;
import kr.co.unipoint.asset.cost.domain.LoanFees;
import kr.co.unipoint.asset.cost.domain.LoanFees.FeeLoan;
import kr.co.unipoint.asset.cost.domain.PriceTerms;
import kr.co.unipoint.asset.inventory.api.PeriodClosings;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 빌려준 대차의 대여료 (API 목록 "대여료 넣기·고치기·비우기 (빌려준 경우)", INV-68, #103). 권한은 컨트롤러가 본다. */
@Service
public class LoanFeeService {

    static final String TARGET = "LOAN_FEE";

    private static final Map<String, String> DEFAULTS =
            Map.of("currency", Currency.KRW, "exchangeRate", "1", "attributionBasis", LoanFeeBasis.SETTLED_DATE.name());

    private final LoanFees fees;
    private final CurrencyRepository currencies;
    private final PeriodClosings closings;
    private final CostChanges changes;
    private final LoanFeeQueries queries;

    LoanFeeService(
            LoanFees fees,
            CurrencyRepository currencies,
            PeriodClosings closings,
            CostChanges changes,
            LoanFeeQueries queries) {
        this.fees = fees;
        this.currencies = currencies;
        this.closings = closings;
        this.changes = changes;
        this.queries = queries;
    }

    /** 없거나 삭제된 대차 404, 빌려준 것(대여)이 아니면 400 {@code LOAN_STATE_INVALID}. */
    @Transactional(readOnly = true)
    public LoanFeeView get(UUID loanDocumentId) {
        LoanFeeQueries.LoanFeeLookup found =
                queries.find(loanDocumentId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (!"OUT".equals(found.direction())) {
            throw new BusinessException(ErrorCode.LOAN_STATE_INVALID, "대여료는 빌려준 대차에만 넣습니다", "INV-68", null);
        }
        return found.fee();
    }

    /**
     * 대여료를 넣거나 고치거나 비운다(행 삭제, #92). 검사 순서: 없거나 삭제된 대차 404 → 대여가 아니거나 취소됨 {@code LOAN_STATE_INVALID} → version 409
     * → 값(통화·환율·소수 자리, 귀속일, 기한이 없는데 기한 기준) → 넣은 대여료를 바꾸거나 비우는데 사유 없음 → 귀속월 마감 {@code PERIOD_CLOSED}(있던 귀속월이
     * 마감됐거나 마감된 달로 귀속을 옮김). 비어 있던 대여료를 처음 넣는 것은 마감된 달에도 된다. 마지막 정산일 기준인데 정산 전이면 귀속월이 없어 잠기지 않는다.
     *
     * @param amount null이면 비운다(다른 항목은 보지 않는다)
     * @param version 지금 대여료의 version. 없던 대여료는 null
     */
    @Transactional
    public LoanFeeView change(
            UUID loanDocumentId,
            BigDecimal amount,
            String currency,
            BigDecimal exchangeRate,
            LocalDate exchangeRateDate,
            LoanFeeBasis attributionBasis,
            LocalDate attributionDate,
            Integer version,
            String reason,
            UUID actorId) {
        FeeLoan loan = fees.lockLoan(loanDocumentId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (!"OUT".equals(loan.direction())) {
            throw new BusinessException(ErrorCode.LOAN_STATE_INVALID, "대여료는 빌려준 대차에만 넣습니다", "INV-68", null);
        }
        if ("CANCELLED".equals(loan.status())) {
            throw new BusinessException(ErrorCode.LOAN_STATE_INVALID, "취소된 대차에는 대여료를 넣지 않습니다", null, null);
        }
        LoanFee old = fees.lock(loanDocumentId).orElse(null);
        boolean stale = old == null ? version != null : !Objects.equals(version, old.version());
        if (stale) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
        LoanFee fee = null;
        if (amount != null) {
            PriceTerms terms = AmountTerms.of(
                    currencies,
                    amount,
                    currency,
                    exchangeRate,
                    exchangeRateDate,
                    old == null ? null : old.terms().currency());
            LoanFeeBasis basis = attributionBasis == null ? LoanFeeBasis.SETTLED_DATE : attributionBasis;
            Attribution.check(basis == LoanFeeBasis.MANUAL, attributionDate, "");
            if (basis == LoanFeeBasis.DUE_DATE && loan.dueDate() == null) {
                throw BusinessException.invalidField("attributionBasis", "NO_DUE_DATE", "기한이 없는 대차는 기한 기준을 쓸 수 없습니다");
            }
            fee = new LoanFee(loanDocumentId, terms, basis, attributionDate, old == null ? 0 : old.version());
        }
        if (Objects.equals(snapshot(old), snapshot(fee))) {
            return get(loanDocumentId);
        }
        if (old != null) {
            ExtraCostService.requireReason(reason, "넣은 대여료를 바꾸거나 비울 때는 사유를 넣어 주세요");
        }
        LocalDate from = attributedOn(old, loan);
        LocalDate to = attributedOn(fee, loan);
        if (closed(from)) {
            throw closedError("귀속월이 마감된 대여료는 바꾸거나 비울 수 없습니다", loanDocumentId);
        }
        // 비어 있던 대여료를 처음 넣는 것은 마감된 달에도 된다(품목 단가와 같다).
        if (old != null && fee != null && !Objects.equals(from, to) && closed(to)) {
            throw closedError("마감된 달로 귀속을 옮길 수 없습니다", loanDocumentId);
        }
        try {
            if (fee == null) {
                fees.delete(loanDocumentId);
            } else if (old == null) {
                fees.insert(fee, actorId);
            } else if (!fees.update(fee, actorId)) {
                throw new BusinessException(ErrorCode.VERSION_CONFLICT);
            }
        } catch (DataIntegrityViolationException e) {
            // 대여료가 없던 대차에 다른 요청이 먼저 넣었다.
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
        CostChangeLog log =
                new CostChangeLog(TARGET, reason == null || reason.isBlank() ? null : reason.strip(), actorId);
        log.diff(loanDocumentId, snapshot(old), snapshot(fee), DEFAULTS);
        changes.saveAll(log.entries());
        return get(loanDocumentId);
    }

    /** 귀속일: 직접 입력이면 넣은 날, 기한 기준이면 기한, 아니면 마지막 정산일(정산 전이면 null). */
    static LocalDate attributedOn(LoanFee fee, FeeLoan loan) {
        if (fee == null) {
            return null;
        }
        return switch (fee.basis()) {
            case MANUAL -> fee.attributionDate();
            case DUE_DATE -> loan.dueDate();
            case SETTLED_DATE -> loan.lastSettledDate();
        };
    }

    private boolean closed(LocalDate date) {
        return date != null && closings.lockClosed(YearMonth.from(date));
    }

    private static BusinessException closedError(String message, UUID loanDocumentId) {
        return new BusinessException(
                ErrorCode.PERIOD_CLOSED, message, "INV-85", Map.of("loanDocumentId", loanDocumentId));
    }

    private static Map<String, String> snapshot(LoanFee fee) {
        if (fee == null) {
            return null;
        }
        Map<String, String> values = new LinkedHashMap<>();
        values.put("amount", CostChangeLog.plain(fee.terms().amount()));
        values.put("currency", fee.terms().currency());
        values.put("exchangeRate", CostChangeLog.plain(fee.terms().exchangeRate()));
        values.put("exchangeRateDate", CostChangeLog.text(fee.terms().exchangeRateDate()));
        values.put("attributionBasis", fee.basis().name());
        values.put("attributionDate", CostChangeLog.text(fee.attributionDate()));
        return values;
    }
}
