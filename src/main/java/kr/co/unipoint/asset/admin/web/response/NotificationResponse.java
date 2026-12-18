package kr.co.unipoint.asset.admin.web.response;

import java.time.OffsetDateTime;
import java.util.UUID;
import kr.co.unipoint.asset.admin.application.AdminRefs.TargetRef;

/**
 * 응답 객체 {@code Notification} (API 명세서 3절).
 *
 * @param notificationType {@code REVIEW_REQUESTED}·{@code REVIEW_APPROVED}·{@code REVIEW_REJECTED}·{@code INTEGRITY_ALERT}·{@code
 *     ALLOCATION_RELEASED}·{@code WARRANTY_EXPIRING}·{@code ATTACHMENT_MISSING}
 * @param target 알림이 가리키는 기록. 없으면 null. 요청 알림은 그 요청({@code REVIEW_REQUEST}), 승인 알림은 요청의 대상({@code
 *     STOCK_TRANSACTION}·{@code STOCK_COUNT}·{@code LOAN_DOCUMENT}), 반려 알림은 요청한 사람에게는 그 요청, 함께 받는 실사 담당자에게는 실사({@code
 *     STOCK_COUNT}), 배정 해제 알림은 그 배정({@code ALLOCATION}), 첨부 없음 알림은 거래 문서({@code TRADE_DOCUMENT}), 보증 만료 알림은 장비가 한 대일 때 그
 *     장비({@code EQUIPMENT})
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
