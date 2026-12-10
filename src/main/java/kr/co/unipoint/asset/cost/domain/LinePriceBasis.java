package kr.co.unipoint.asset.cost.domain;

/** 품목 단가의 귀속 기준 (#103): 문서 일자(기본)·그 품목의 마지막 처리일·직접 입력. */
public enum LinePriceBasis {
    DOCUMENT_DATE,
    FULFILLED_DATE,
    MANUAL
}
