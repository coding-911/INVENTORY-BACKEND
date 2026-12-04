package kr.co.unipoint.asset.admin.application;

import java.time.OffsetDateTime;
import java.util.UUID;
import kr.co.unipoint.asset.admin.application.AdminRefs.TargetRef;
import kr.co.unipoint.asset.admin.application.AdminRefs.UserRef;
import kr.co.unipoint.asset.admin.domain.ReviewKind;
import kr.co.unipoint.asset.admin.domain.ReviewStatus;

/** 승인·확인 요청 조회 결과 (응답 객체 {@code ReviewRequest}). */
public record ReviewView(
        UUID id,
        String requestType,
        ReviewKind kind,
        TargetRef target,
        ReviewStatus status,
        String summary,
        UserRef requestedBy,
        OffsetDateTime requestedAt,
        UserRef reviewer,
        UserRef decidedBy,
        OffsetDateTime decidedAt,
        String decisionReason,
        int version) {}
