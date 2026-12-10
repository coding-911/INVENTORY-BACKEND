package kr.co.unipoint.asset.warehouse.api;

import java.util.UUID;

/**
 * 재고 처리가 보는 위치 값.
 *
 * @param locationType {@code INTERNAL}(자사 창고), {@code REPAIR}(수리처), {@code LOAN_OUT}(대여처), {@code CUSTOMER_SITE}(고객사 현장)
 * @param partnerId 외부 위치(수리처·대여처·고객사 현장)의 거래처. 자사 창고 위치면 null
 * @param active 사용 중인지. 사용 중지된 위치는 새 처리의 도착지로 고를 수 없다
 */
public record LocationSnapshot(UUID id, String locationType, UUID partnerId, boolean active) {

    public static final String INTERNAL = "INTERNAL";
    public static final String REPAIR = "REPAIR";
    public static final String LOAN_OUT = "LOAN_OUT";
    public static final String CUSTOMER_SITE = "CUSTOMER_SITE";

    public boolean internal() {
        return INTERNAL.equals(locationType);
    }
}
