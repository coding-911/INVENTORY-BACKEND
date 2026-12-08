package kr.co.unipoint.asset.admin.api;

import java.util.UUID;

/** 다른 모듈이 만드는 알림 (docs/dev/directory-structure.md 5절: 다른 모듈은 admin의 api로 알림을 만든다). 구현은 admin. 호출하는 쪽 트랜잭션 안에서 부른다. */
public interface Notifications {

    /**
     * 배정이 자동으로 풀렸다(#88·INV-81, 종류 {@code ALLOCATION_RELEASED}). 대상은 그 배정이다.
     *
     * @param recipientUserId 그 배정을 만든 사람
     * @param message 무엇이 왜 풀렸는지 한 줄
     */
    void allocationReleased(UUID recipientUserId, UUID allocationId, String message);
}
