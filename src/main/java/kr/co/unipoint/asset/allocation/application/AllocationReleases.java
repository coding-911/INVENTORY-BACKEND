package kr.co.unipoint.asset.allocation.application;

import java.util.UUID;
import kr.co.unipoint.asset.admin.api.Notifications;
import kr.co.unipoint.asset.allocation.domain.Allocation;
import kr.co.unipoint.asset.allocation.domain.AllocationEventRepository;
import kr.co.unipoint.asset.allocation.domain.AllocationRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * 자동 해제 (#88 ④⑤, INV-81): 검수 불량·불량 입고·잔량 마감으로 배정을 풀고 그 배정을 만든 사람에게 알린다({@code ALLOCATION_RELEASED}). 이력은 그
 * 일을 한 재고 처리 묶음을 가리켜 처리 상세에 보인다. 부르는 쪽이 배정 행을 잠근 트랜잭션 안에서 부른다.
 */
@Component
class AllocationReleases {

    private final AllocationRepository allocations;
    private final AllocationEventRepository events;
    private final AllocationQueries queries;
    private final ObjectProvider<Notifications> notifications;

    AllocationReleases(
            AllocationRepository allocations,
            AllocationEventRepository events,
            AllocationQueries queries,
            ObjectProvider<Notifications> notifications) {
        this.allocations = allocations;
        this.events = events;
        this.queries = queries;
        this.notifications = notifications;
    }

    /**
     * 남은 수량 중 {@code quantity}(남은 수량보다 많으면 전부)를 푼다.
     *
     * @param reason 이력·알림에 남길 까닭
     * @param transactionId 재고 처리로 풀렸으면 그 묶음, 아니면 null
     * @return 풀린 수량. 남은 수량이 없으면 0이고 아무것도 하지 않는다
     */
    int release(Allocation allocation, int quantity, String reason, UUID transactionId, UUID actorId) {
        int released = Math.min(quantity, allocation.remainingQuantity());
        if (released <= 0) {
            return 0;
        }
        events.saveAndFlush(allocation.releasePart(released, reason, actorId).inTransaction(transactionId));
        allocations.saveAndFlush(allocation);
        AllocationView view = queries.find(allocation.id()).orElseThrow();
        String project = view.target().project() == null
                ? ""
                : view.target().project().projectCode() + " "
                        + view.target().project().projectName() + " · ";
        String message = project + view.product().itemCode() + " " + released + "개: " + reason;
        notifications.ifAvailable(n -> n.allocationReleased(allocation.createdBy(), allocation.id(), message));
        return released;
    }
}
