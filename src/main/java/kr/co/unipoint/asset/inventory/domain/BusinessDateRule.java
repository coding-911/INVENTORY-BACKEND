package kr.co.unipoint.asset.inventory.domain;

import java.time.LocalDate;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;

/**
 * 업무 날짜 규칙 (INV-15·16, API 명세서 1.10). 미래 날짜는 안 되고, 오늘부터 7일 전까지만 된다. 7일 제한은 {@code RECORD_CORRECT} 권한자와 {@code
 * STOCK_ADJUST} 동작에는 없다. 마감된 달은 따로 본다.
 */
public final class BusinessDateRule {

    static final int DAYS_BACK = 7;

    private BusinessDateRule() {}

    /** @param noDayLimit 7일 제한을 보지 않는지 */
    public static void check(LocalDate businessDate, LocalDate today, boolean noDayLimit) {
        if (businessDate.isAfter(today)) {
            throw new BusinessException(ErrorCode.BUSINESS_DATE_FUTURE, null, "INV-15", null);
        }
        if (!noDayLimit && businessDate.isBefore(today.minusDays(DAYS_BACK))) {
            throw new BusinessException(ErrorCode.BUSINESS_DATE_TOO_OLD, null, "INV-16", null);
        }
    }
}
