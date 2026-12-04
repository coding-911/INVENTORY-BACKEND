package kr.co.unipoint.asset.admin.application;

import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.admin.domain.ReviewKind;
import kr.co.unipoint.asset.admin.domain.ReviewStatus;

/**
 * 대기함 목록 조건.
 *
 * @param statuses 비면 모든 상태
 * @param requestedBy 요청한 사람. {@code APPROVE}가 없으면 서비스가 로그인한 사람으로 고정한다
 * @param reviewer 지정된 승인자
 */
public record ReviewFilter(
        List<ReviewStatus> statuses, ReviewKind kind, String requestType, UUID requestedBy, UUID reviewer) {

    public ReviewFilter {
        statuses = statuses == null ? List.of() : List.copyOf(statuses);
    }
}
