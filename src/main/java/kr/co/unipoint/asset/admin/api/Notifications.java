package kr.co.unipoint.asset.admin.api;

import java.util.List;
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

    /**
     * 보증 만료가 가까워졌다(#95, 종류 {@code WARRANTY_EXPIRING}). 장비가 하나면 대상은 그 장비, 여러 대면 대상이 없고 화면은 보증 목록을 연다.
     *
     * @param recipientUserId {@code STOCK_OPERATE} 권한자
     * @param equipmentId 장비가 한 대일 때만, 아니면 null
     * @param count 이번에 새로 알릴 보증 수
     * @param message 어떤 장비가 언제 만료되는지
     */
    void warrantyExpiring(UUID recipientUserId, UUID equipmentId, int count, String message);

    /**
     * 첨부 파일이 디스크에 없다(API 명세서 1.15, 종류 {@code ATTACHMENT_MISSING}). 대상은 그 첨부가 붙은 거래 문서다. 같은 알림을 아직 읽지 않은
     * 사람에게는 다시 보내지 않는다. 호출하는 쪽에 트랜잭션이 없어도 되도록 따로 저장한다(열기는 실패로 끝난다).
     *
     * @param recipientUserIds {@code AUDIT_VIEW} 권한자
     * @param message 어느 파일인지
     */
    void attachmentMissing(List<UUID> recipientUserIds, UUID documentId, String message);
}
