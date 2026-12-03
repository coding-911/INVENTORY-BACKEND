package kr.co.unipoint.asset.project.domain;

/** 거래 문서 상태 (재고 원장 처리 규칙 11.1). */
public enum TradeDocumentStatus {
    DRAFT,
    CONFIRMED,
    COMPLETED,
    CANCELLED
}
