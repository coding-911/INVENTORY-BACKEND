package kr.co.unipoint.asset.loan.domain;

/** 정산 방식: ① 같은 장비로 갚기·받기 ② 사들이기·팔기(거래 전환) ③ 그대로 돌려주기·돌려받기. */
public enum SettlementMethod {
    IN_KIND,
    CONVERT,
    RETURN_ORIGINAL
}
