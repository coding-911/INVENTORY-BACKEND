package kr.co.unipoint.asset.admin.web.response;

import java.time.OffsetDateTime;
import java.util.UUID;
import kr.co.unipoint.asset.admin.application.AdminRefs.TargetRef;
import kr.co.unipoint.asset.admin.application.AdminRefs.UserRef;
import kr.co.unipoint.asset.admin.domain.ReviewKind;
import kr.co.unipoint.asset.admin.domain.ReviewStatus;

/**
 * 응답 객체 {@code ReviewRequest} (API 명세서 3절).
 *
 * @param kind 요청 종류로 정해진다. {@code APPROVAL}은 승인·반려, {@code CONFIRM}은 확인
 * @param target 확인·승인할 대상. 화면이 대상 상세(처리 묶음·장비 등)를 따로 불러 보여 준다
 * @param decidedBy 처리 전이면 null
 * @param decisionReason 승인 의견·반려 사유·확인 메모
 */
public record ReviewRequestResponse(
        UUID id,
        String requestType,
        ReviewKind kind,
        TargetRef target,
        ReviewStatus status,
        String summary,
        UserRef requestedBy,
        OffsetDateTime requestedAt,
        UserRef decidedBy,
        OffsetDateTime decidedAt,
        String decisionReason,
        int version) {}
