package kr.co.unipoint.asset.admin.domain;

/** 요청 종류로 정해지는 처리 방식 (응답의 {@code kind}). 승인은 처리 전에 승인·반려, 확인은 이미 반영된 처리를 나중에 확인한다. */
public enum ReviewKind {
    APPROVAL,
    CONFIRM
}
