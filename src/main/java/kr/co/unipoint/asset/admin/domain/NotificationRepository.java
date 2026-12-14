package kr.co.unipoint.asset.admin.domain;

import java.util.Collection;
import java.util.UUID;

/** 알림 저장소. 구현은 {@code infrastructure/persistence}. */
public interface NotificationRepository {

    Notification save(Notification notification);

    /** 받는 사람의 읽지 않은 알림 중 {@code ids}만 읽음으로 바꾼다. 남의 알림·이미 읽은 알림은 건너뛴다. @return 바꾼 수 */
    int markRead(UUID recipientUserId, Collection<UUID> ids);

    /** 받는 사람의 읽지 않은 알림을 모두 읽음으로 바꾼다. @return 바꾼 수 */
    int markAllRead(UUID recipientUserId);

    /** 같은 받는 사람·종류·대상·내용의 읽지 않은 알림이 있는지. 같은 문제를 열 때마다 다시 알리지 않으려고 쓴다. */
    boolean existsByRecipientUserIdAndNotificationTypeAndTargetIdAndMessageAndReadAtIsNull(
            UUID recipientUserId, String notificationType, UUID targetId, String message);
}
