package kr.co.unipoint.asset.admin.api;

import java.util.UUID;

/**
 * 승인형 요청을 승인하거나 반려했다 (docs/dev/directory-structure.md 5절 "ReviewDecided"). 같은 트랜잭션 안에서 동기로 알린다. 대상 모듈이
 * {@code requestType}을 보고 받아 처리하고(승인: 반영, 반려: 되돌림), 예외를 던지면 승인·반려도 저장되지 않는다.
 *
 * @param approved 승인이면 true, 반려면 false
 * @param reason 승인 의견 또는 반려 사유
 */
public record ReviewDecided(
        UUID requestId,
        String requestType,
        String targetType,
        UUID targetId,
        boolean approved,
        String reason,
        UUID actorId) {}
