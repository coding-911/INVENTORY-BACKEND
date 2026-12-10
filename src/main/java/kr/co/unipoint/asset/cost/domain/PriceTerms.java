package kr.co.unipoint.asset.cost.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;

/**
 * 원래 통화의 금액과 환율 (API 명세서 1.12, #94). 외화면 환율과 환율 기준일을 사람이 넣는다.
 *
 * @param amount 원래 통화 금액(0 이상)
 * @param currency 통화 코드
 * @param exchangeRate 원래 통화 1단위의 원화 값. 원화는 1
 * @param exchangeRateDate 원화는 null
 */
public record PriceTerms(BigDecimal amount, String currency, BigDecimal exchangeRate, LocalDate exchangeRateDate) {

    /**
     * 통화가 없으면 원화. 원화인데 환율이 1이 아니거나 환율이 0 이하면 400 {@code EXCHANGE_RATE_INVALID}, 외화인데 환율·환율 기준일이 없으면 400 {@code
     * VALIDATION_FAILED}(INV-84). 원화는 환율 기준일을 버린다.
     *
     * @param field 오류의 필드 이름 앞부분(예: {@code lines[0].})
     */
    public static PriceTerms of(
            BigDecimal amount, String currency, BigDecimal exchangeRate, LocalDate exchangeRateDate, String field) {
        String code = currency == null ? Currency.KRW : currency;
        if (exchangeRate != null && exchangeRate.signum() <= 0) {
            throw new BusinessException(ErrorCode.EXCHANGE_RATE_INVALID);
        }
        if (Currency.KRW.equals(code)) {
            if (exchangeRate != null && exchangeRate.compareTo(BigDecimal.ONE) != 0) {
                throw new BusinessException(ErrorCode.EXCHANGE_RATE_INVALID);
            }
            return new PriceTerms(amount, code, BigDecimal.ONE, null);
        }
        if (exchangeRate == null) {
            throw BusinessException.invalidField(field + "exchangeRate", "REQUIRED", "외화는 환율을 넣어 주세요");
        }
        if (exchangeRateDate == null) {
            throw BusinessException.invalidField(field + "exchangeRateDate", "REQUIRED", "외화는 환율 기준일을 넣어 주세요");
        }
        return new PriceTerms(amount, code, exchangeRate, exchangeRateDate);
    }

    /** 원화 환산 단가: 금액 × 환율, 소수 넷째 자리 반올림. */
    public BigDecimal krw() {
        return amount.multiply(exchangeRate).setScale(4, RoundingMode.HALF_UP);
    }

    public boolean krwCurrency() {
        return Currency.KRW.equals(currency);
    }
}
