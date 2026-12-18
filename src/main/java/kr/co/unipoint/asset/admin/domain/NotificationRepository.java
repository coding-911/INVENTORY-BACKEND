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

    /** 이 승인·확인 요청들을 가리키는 요청 알림({@code REVIEW_REQUESTED})을 받는 사람과 상관없이 읽음으로 바꾼다. 처리가 끝난 요청을 다시 보지 않게 한다. @return 바꾼 수 */
    int markReviewRequestedRead(Collection<UUID> requestIds);

    /** 같은 받는 사람·종류·대상·내용의 읽지 않은 알림이 있는지. 같은 문제를 열 때마다 다시 알리지 않으려고 쓴다. */
    boolean existsByRecipientUserIdAndNotificationTypeAndTargetIdAndMessageAndReadAtIsNull(
            UUID recipientUserId, String notificationType, UUID targetId, String message);
}
