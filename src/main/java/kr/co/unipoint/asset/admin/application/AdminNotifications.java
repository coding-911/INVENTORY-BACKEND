package kr.co.unipoint.asset.admin.application;

import java.util.UUID;
import kr.co.unipoint.asset.admin.api.Notifications;
import kr.co.unipoint.asset.admin.domain.Notification;
import kr.co.unipoint.asset.admin.domain.NotificationRepository;
import org.springframework.stereotype.Component;

/** {@link Notifications} 구현. */
@Component
class AdminNotifications implements Notifications {

    private final NotificationRepository notifications;

    AdminNotifications(NotificationRepository notifications) {
        this.notifications = notifications;
    }

    @Override
    public void allocationReleased(UUID recipientUserId, UUID allocationId, String message) {
        notifications.save(Notification.allocationReleased(recipientUserId, allocationId, message));
    }

    @Override
    public void warrantyExpiring(UUID recipientUserId, UUID equipmentId, int count, String message) {
        notifications.save(Notification.warrantyExpiring(recipientUserId, equipmentId, count, message));
    }
}
