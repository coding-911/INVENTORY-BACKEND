package kr.co.unipoint.asset.admin.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;

/** 화면 알림 ({@code admin.notifications}, #84·#98). 지우지 않고 읽은 시각만 채운다. */
@Entity
@Table(schema = "admin", name = "notifications")
public class Notification {

    /** 승인 요청이 반려됐다. 요청한 사람에게 간다. */
    public static final String REVIEW_REJECTED = "REVIEW_REJECTED";

    /** 대상 유형: 승인·확인 요청. */
    public static final String TARGET_REVIEW_REQUEST = "REVIEW_REQUEST";

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private UUID recipientUserId;

    private String notificationType;

    private String title;

    private String message;

    private String targetType;

    private UUID targetId;

    private Instant createdAt;

    private Instant readAt;

    protected Notification() {}

    private Notification(
            UUID recipientUserId,
            String notificationType,
            String title,
            String message,
            String targetType,
            UUID targetId) {
        this.recipientUserId = recipientUserId;
        this.notificationType = notificationType;
        this.title = title;
        this.message = message;
        this.targetType = targetType;
        this.targetId = targetId;
        this.createdAt = Instant.now();
    }

    /** 반려 알림. 요청 요약과 반려 사유를 보이고, 대상은 그 요청이다. */
    public static Notification reviewRejected(ReviewRequest request) {
        String summary = request.summary() == null ? "" : request.summary() + "\n";
        return new Notification(
                request.requestedBy(),
                REVIEW_REJECTED,
                "승인 요청이 반려되었습니다",
                summary + "반려 사유: " + request.decisionReason(),
                TARGET_REVIEW_REQUEST,
                request.id());
    }
}
