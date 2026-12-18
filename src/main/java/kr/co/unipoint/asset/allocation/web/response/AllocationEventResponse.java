package kr.co.unipoint.asset.allocation.web.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.OffsetDateTime;
import kr.co.unipoint.asset.allocation.application.Refs.AllocationRef;
import kr.co.unipoint.asset.allocation.application.Refs.AllocationTransactionRef;
import kr.co.unipoint.asset.allocation.application.Refs.UserRef;
import kr.co.unipoint.asset.allocation.domain.AllocationAction;

/**
 * 배정 이력 한 줄.
 *
 * @param quantity 배정 = 배정한 수량, 변경 = 늘거나 준 수량(줄면 음수), 해제 = 풀린 수량, 소진 = 출고로 쓴 수량(출고 취소로 되돌리면 음수), 전환 =
 *     출처가 바뀐 수량(처리 취소로 되돌리면 음수), 옮김 = 옮긴 수량
 * @param relatedAllocation 옮김({@code MOVE_OUT}·{@code MOVE_IN})·전환({@code CONVERT})에만. 내보냄·전환 전 배정은 새 배정, 받음·전환 뒤 배정은 원래 배정. 상대의 출처(sourceType)로 방향을 가린다
 * @param transaction 이 이력을 만든 재고 처리 묶음{id, transactionNo, transactionType}(입고·검수 전환, 출고 소진, 자동 해제). 처리 취소로 되돌린
 *     줄(음수)은 취소된 원래 묶음이다. 직접 배정·바꾸기·해제·옮기기는 null
 */
public record AllocationEventResponse(
        AllocationAction action,
        int quantity,
        String reason,
        UserRef actedBy,
        OffsetDateTime actedAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) AllocationRef relatedAllocation,
        AllocationTransactionRef transaction) {}
