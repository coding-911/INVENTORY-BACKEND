package kr.co.unipoint.asset.admin.application;

import java.time.OffsetDateTime;
import java.util.UUID;
import kr.co.unipoint.asset.admin.application.AdminRefs.TargetRef;

/** 알림 조회 결과 (응답 객체 {@code Notification}). @param target 없으면 null */
public record NotificationView(
        UUID id,
        String notificationType,
        String title,
        String message,
        TargetRef target,
        OffsetDateTime createdAt,
        OffsetDateTime readAt) {}
