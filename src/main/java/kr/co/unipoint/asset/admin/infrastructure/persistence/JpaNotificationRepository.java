package kr.co.unipoint.asset.admin.infrastructure.persistence;

import java.util.Collection;
import java.util.UUID;
import kr.co.unipoint.asset.admin.domain.Notification;
import kr.co.unipoint.asset.admin.domain.NotificationRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/** {@link NotificationRepository}의 Spring Data 구현. 읽음 표시는 한 문장으로 바꾼다. */
interface JpaNotificationRepository extends JpaRepository<Notification, UUID>, NotificationRepository {

    @Override
    @Modifying
    @Query(value = """
            UPDATE admin.notifications SET read_at = now()
            WHERE recipient_user_id = :recipientUserId AND read_at IS NULL AND id IN (:ids)
            """, nativeQuery = true)
    int markRead(UUID recipientUserId, Collection<UUID> ids);

    @Override
    @Modifying
    @Query(value = """
            UPDATE admin.notifications SET read_at = now()
            WHERE recipient_user_id = :recipientUserId AND read_at IS NULL
            """, nativeQuery = true)
    int markAllRead(UUID recipientUserId);

    /** 대상 조건은 {@code ix_notifications_target_id}를 쓴다. */
    @Override
    @Modifying
    @Query(value = """
            UPDATE admin.notifications SET read_at = now()
            WHERE target_id IN (:requestIds) AND notification_type = 'REVIEW_REQUESTED'
              AND target_type = 'REVIEW_REQUEST' AND read_at IS NULL
            """, nativeQuery = true)
    int markReviewRequestedRead(Collection<UUID> requestIds);
}
