package kr.co.unipoint.asset.admin.domain;

/** 승인·확인 요청 상태. 승인 종류는 APPROVED·REJECTED, 확인 종류는 CONFIRMED로 끝난다. */
public enum ReviewStatus {
    PENDING,
    APPROVED,
    REJECTED,
    CONFIRMED
}
