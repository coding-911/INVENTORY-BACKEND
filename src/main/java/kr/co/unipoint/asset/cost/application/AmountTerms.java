package kr.co.unipoint.asset.cost.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.cost.domain.Currency;
import kr.co.unipoint.asset.cost.domain.CurrencyRepository;
import kr.co.unipoint.asset.cost.domain.PriceTerms;

/** 부대비용·대여료 같은 금액(단가가 아님)의 통화·환율·소수 자리 검사 (API 명세서 1.12, V4). */
final class AmountTerms {

    private AmountTerms() {}

    /**
     * 통화·환율을 검사하고({@link PriceTerms#of}), 새로 고른 통화가 꺼졌으면 400 {@code CURRENCY_INACTIVE}(꺼진 통화로 넣은 금액은 통화를 그대로 두고
     * 고칠 수 있다), 금액이 통화의 소수 자리(원화 0, 달러 2)를 넘으면 400 {@code VALIDATION_FAILED}.
     *
     * @param oldCurrency 지금 저장된 통화. 새 금액이면 null
     */
    static PriceTerms of(
            CurrencyRepository currencies,
            BigDecimal amount,
            String currency,
            BigDecimal exchangeRate,
            LocalDate exchangeRateDate,
            String oldCurrency) {
        PriceTerms terms = PriceTerms.of(amount, currency, exchangeRate, exchangeRateDate, "");
        Currency found = currencies.findById(terms.currency()).orElse(null);
        if (found == null || (!found.active() && !terms.currency().equals(oldCurrency))) {
            throw new BusinessException(ErrorCode.CURRENCY_INACTIVE);
        }
        if (amount.stripTrailingZeros().scale() > found.minorUnit()) {
            throw BusinessException.invalidField(
                    "amount",
                    "SCALE",
                    found.minorUnit() == 0
                            ? terms.currency() + "는 소수 없이 넣습니다"
                            : "%s는 소수 %d자리까지 넣습니다".formatted(terms.currency(), found.minorUnit()));
        }
        return terms;
    }
}
