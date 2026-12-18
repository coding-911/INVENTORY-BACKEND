package kr.co.unipoint.asset.admin.api;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 대상 화면에 보이는 승인·확인 요청 한 건 (응답 객체 {@code ReviewSummary}, API 명세서 3절). 대상을 볼 수 있는 사람은 요청 상세 권한과 상관없이 결과·사유를 본다.
 *
 * @param requestType {@link ReviewRequests}의 요청 종류
 * @param requestedBy 요청한 사람. 화면은 {@code APPROVE}가 없으면 자기가 올린 요청만 상세로 연다
 * @param reviewer 요청할 때 고른 승인자. 없으면 null
 * @param decidedBy 대기 중이면 null
 * @param decidedAt 대기 중이면 null
 * @param decisionReason 승인 의견·반려 사유·확인 메모. 없으면 null
 */
public record ReviewSummary(
        UUID id,
        String requestType,
        ReviewKind kind,
        ReviewStatus status,
        UserRef requestedBy,
        OffsetDateTime requestedAt,
        UserRef reviewer,
        UserRef decidedBy,
        OffsetDateTime decidedAt,
        String decisionReason) {

    /** OpenAPI 스키마 이름이 같은 다른 모듈의 {@code UserRef}와 필드를 똑같이 둔다. */
    public record UserRef(UUID id, String name) {}
}
