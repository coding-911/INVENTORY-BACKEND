package kr.co.unipoint.asset.admin.web.response;

import java.time.OffsetDateTime;
import java.util.UUID;
import kr.co.unipoint.asset.admin.application.AdminRefs.TargetRef;

/**
 * 응답 객체 {@code Notification} (API 명세서 3절).
 *
 * @param notificationType {@code REVIEW_REJECTED}·{@code INTEGRITY_ALERT}·{@code ALLOCATION_RELEASED}·{@code WARRANTY_EXPIRING}·{@code ATTACHMENT_MISSING}
 * @param target 알림이 가리키는 기록. 없으면 null. 반려 알림은 그 승인 요청({@code REVIEW_REQUEST}), 보증 만료 알림은 장비가 한 대일 때 그 장비({@code
 *     EQUIPMENT})
 * @param readAt 읽지 않았으면 null
 */
public record NotificationResponse(
        UUID id,
        String notificationType,
        String title,
        String message,
        TargetRef target,
        OffsetDateTime createdAt,
        OffsetDateTime readAt) {}
