package kr.co.unipoint.asset.admin.api;

import java.util.UUID;

/**
 * 승인형 요청을 승인하거나 반려했거나, 요청자가 거뒀다 (docs/dev/directory-structure.md 5절 "ReviewDecided"). 같은 트랜잭션 안에서 동기로 알린다. 대상 모듈이
 * {@code requestType}을 보고 받아 처리하고(승인: 반영, 반려·거둠: 되돌림), 예외를 던지면 승인·반려·거둠도 저장되지 않는다.
 *
 * @param status {@code APPROVED}·{@code REJECTED}·{@code WITHDRAWN}
 * @param reason 승인 의견, 반려 사유 또는 거둔 사유
 */
public record ReviewDecided(
        UUID requestId,
        String requestType,
        String targetType,
        UUID targetId,
        ReviewStatus status,
        String reason,
        UUID actorId) {

    public boolean approved() {
        return status == ReviewStatus.APPROVED;
    }

    /** 요청자가 거뒀다. 대상은 반려가 아니라 요청 전으로 돌아간다. */
    public boolean withdrawn() {
        return status == ReviewStatus.WITHDRAWN;
    }
}
