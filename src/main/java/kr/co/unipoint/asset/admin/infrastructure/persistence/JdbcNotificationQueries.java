package kr.co.unipoint.asset.admin.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.admin.application.AdminRefs.TargetRef;
import kr.co.unipoint.asset.admin.application.NotificationQueries;
import kr.co.unipoint.asset.admin.application.NotificationView;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** {@code admin.notifications} 읽기. 받는 사람 조건은 {@code ix_notifications_recipient_user_id_read_at}를 쓴다. 최근 것부터(정렬 바꾸기 없음). */
@Component
class JdbcNotificationQueries implements NotificationQueries {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final JdbcClient jdbc;

    JdbcNotificationQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Page<NotificationView> findPage(UUID recipientUserId, boolean unreadOnly, Pageable pageable) {
        String where = "WHERE recipient_user_id = :userId" + (unreadOnly ? " AND read_at IS NULL" : "");
        long total = jdbc.sql("SELECT count(*) FROM admin.notifications " + where)
                .param("userId", recipientUserId)
                .query(Long.class)
                .single();
        List<NotificationView> items = total == 0
                ? List.of()
                : jdbc.sql("""
                                SELECT id, notification_type, title, message, target_type, target_id, created_at, read_at
                                FROM admin.notifications
                                """ + where + " ORDER BY created_at DESC, id DESC LIMIT :limit OFFSET :offset")
                        .param("userId", recipientUserId)
                        .param("limit", pageable.getPageSize())
                        .param("offset", pageable.getOffset())
                        .query(JdbcNotificationQueries::notification)
                        .list();
        return new PageImpl<>(items, pageable, total);
    }

    @Override
    public long countUnread(UUID recipientUserId) {
        return jdbc.sql(
                        "SELECT count(*) FROM admin.notifications WHERE recipient_user_id = :userId AND read_at IS NULL")
                .param("userId", recipientUserId)
                .query(Long.class)
                .single();
    }

    private static NotificationView notification(ResultSet rs, int rowNum) throws SQLException {
        String targetType = rs.getString("target_type");
        return new NotificationView(
                rs.getObject("id", UUID.class),
                rs.getString("notification_type"),
                rs.getString("title"),
                rs.getString("message"),
                targetType == null ? null : new TargetRef(targetType, rs.getObject("target_id", UUID.class)),
                seoul(rs.getObject("created_at", OffsetDateTime.class)),
                seoul(rs.getObject("read_at", OffsetDateTime.class)));
    }

    private static OffsetDateTime seoul(OffsetDateTime value) {
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }
}
