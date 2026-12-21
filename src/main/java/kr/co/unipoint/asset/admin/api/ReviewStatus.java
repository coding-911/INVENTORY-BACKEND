package kr.co.unipoint.asset.admin.api;

/**
 * 승인·확인 요청 상태. 승인 종류는 APPROVED·REJECTED·WITHDRAWN, 확인 종류는 CONFIRMED로 끝난다. WITHDRAWN(거둠)은 요청자가 거뒀거나 대상이
 * 취소·삭제·다시 세기로 닫힌 것이다.
 */
public enum ReviewStatus {
    PENDING,
    APPROVED,
    REJECTED,
    WITHDRAWN,
    CONFIRMED
}
