package kr.co.unipoint.asset.cost.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 통화 ({@code cost.currencies}, 테이블 정의서 cost). 금액 기록이 코드로 가리키므로 삭제하지 않고 끈다. 코드·소수 자리는 바꾸지 않는다 (API 명세서
 * 1.9, API 목록 "통화 수정").
 *
 * <p>감사 컬럼·{@code version}이 없는 코드 표다({@code MASTER_MANAGE}만 드물게 바꿈, 1.9). id가 통화 코드라 새 통화는 {@link
 * CurrencyRepository#insert}로 넣는다.
 */
@Entity
@Table(schema = "cost", name = "currencies")
public class Currency {

    public static final String KRW = "KRW";

    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 3)
    private String code;

    private String name;

    private short minorUnit;

    @Column(name = "is_active")
    private boolean active;

    protected Currency() {}

    private Currency(String code, String name, short minorUnit, boolean active) {
        this.code = code;
        this.name = name;
        this.minorUnit = minorUnit;
        this.active = active;
    }

    public static Currency create(String code, String name, short minorUnit, boolean active) {
        return new Currency(code, name, minorUnit, active);
    }

    /** 켜진 통화. 꺼진 통화로는 새 금액을 넣지 않는다(API 명세서 1.12). */
    public boolean active() {
        return active;
    }

    public void rename(String name) {
        this.name = name;
    }

    /** 금액을 넣을 수 있는 소수 자리 수(ISO 4217). 원화 0, 달러 2. */
    public short minorUnit() {
        return minorUnit;
    }

    /** 원화는 모든 금액의 기본 통화라 끌 수 없다. */
    public void changeActive(boolean active) {
        if (!active && KRW.equals(code)) {
            throw new BusinessException(ErrorCode.CURRENCY_KRW_REQUIRED);
        }
        this.active = active;
    }
}
