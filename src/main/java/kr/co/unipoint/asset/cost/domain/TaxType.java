package kr.co.unipoint.asset.cost.domain;

/** 과세 구분: 과세·영세율·면세. 마진은 공급가액 기준이라 계산에 쓰지 않고 표시만 한다(#79). */
public enum TaxType {
    TAXABLE,
    ZERO_RATED,
    EXEMPT
}
