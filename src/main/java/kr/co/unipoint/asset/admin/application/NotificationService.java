package kr.co.unipoint.asset.admin.application;

import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.admin.domain.NotificationRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 내 알림 (API 목록 "내 알림 목록", "알림 읽음 표시", #98). 로그인한 사람의 알림만 보고 바꾼다. 알림은 지우지 않는다. */
@Service
public class NotificationService {

    private final NotificationRepository notifications;
    private final NotificationQueries queries;

    NotificationService(NotificationRepository notifications, NotificationQueries queries) {
        this.notifications = notifications;
        this.queries = queries;
    }

    /** @param unreadCount {@code unreadOnly}와 상관없이 읽지 않은 알림 수(화면 상단 표시). 뺀 종류는 세지 않는다 */
    public record NotificationPage(Page<NotificationView> page, long unreadCount) {}

    /** @param excludeTypes 목록과 읽지 않은 수 모두에서 뺄 종류 */
    @Transactional(readOnly = true)
    public NotificationPage list(UUID userId, boolean unreadOnly, List<String> excludeTypes, Pageable pageable) {
        return new NotificationPage(
                queries.findPage(userId, unreadOnly, excludeTypes, pageable),
                queries.countUnread(userId, excludeTypes));
    }

    /**
     * @param ids {@code all}이 아니면 읽음으로 바꿀 알림. 남의 알림·이미 읽은 알림은 건너뛴다
     * @return 읽음으로 바꾼 수
     */
    @Transactional
    public int markRead(UUID userId, List<UUID> ids, boolean all) {
        if (all) {
            return notifications.markAllRead(userId);
        }
        return ids.isEmpty() ? 0 : notifications.markRead(userId, ids);
    }
}
