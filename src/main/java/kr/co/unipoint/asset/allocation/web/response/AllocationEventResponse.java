package kr.co.unipoint.asset.allocation.web.response;

import java.time.OffsetDateTime;
import kr.co.unipoint.asset.allocation.application.Refs.UserRef;
import kr.co.unipoint.asset.allocation.domain.AllocationAction;

/**
 * 배정 이력 한 줄.
 *
 * @param quantity 배정 = 배정한 수량, 변경 = 늘거나 준 수량(줄면 음수), 해제 = 풀린 수량, 소진 = 출고로 쓴 수량, 전환 = 출처가 바뀐 수량
 */
public record AllocationEventResponse(
        AllocationAction action, int quantity, String reason, UserRef actedBy, OffsetDateTime actedAt) {}
