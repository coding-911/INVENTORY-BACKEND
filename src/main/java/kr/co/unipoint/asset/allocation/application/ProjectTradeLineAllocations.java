package kr.co.unipoint.asset.allocation.application;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.allocation.domain.Allocation;
import kr.co.unipoint.asset.allocation.domain.AllocationRepository;
import kr.co.unipoint.asset.project.api.TradeLineAllocations;
import org.springframework.stereotype.Component;

/** {@link TradeLineAllocations} 구현 (#88, INV-66). 거래 문서·프로젝트를 바꾸는 트랜잭션 안에서 불린다. */
@Component
class ProjectTradeLineAllocations implements TradeLineAllocations {

    private static final String LINE_CLOSED = "발주 품목 잔량 마감";

    private final AllocationRepository allocations;
    private final AllocationQueries queries;
    private final AllocationReleases releases;
    private final LoanNumbers loanNumbers;

    ProjectTradeLineAllocations(
            AllocationRepository allocations,
            AllocationQueries queries,
            AllocationReleases releases,
            LoanNumbers loanNumbers) {
        this.allocations = allocations;
        this.queries = queries;
        this.releases = releases;
        this.loanNumbers = loanNumbers;
    }

    @Override
    public boolean anyActive(Collection<UUID> tradeLineIds) {
        return !tradeLineIds.isEmpty() && queries.anyActiveByLine(tradeLineIds);
    }

    @Override
    public Map<UUID, Integer> plannedByLine(Collection<UUID> tradeLineIds) {
        return tradeLineIds.isEmpty() ? Map.of() : queries.plannedByLine(tradeLineIds);
    }

    @Override
    public List<ReleasedAllocation> releaseForClosedLine(UUID tradeLineId, UUID transactionId, UUID actorId) {
        List<ReleasedAllocation> result = new ArrayList<>();
        for (Allocation a : allocations.lockActivePlanned(tradeLineId)) {
            int released = releases.release(a, a.remainingQuantity(), LINE_CLOSED, transactionId, actorId);
            AllocationView view = queries.find(a.id()).orElseThrow();
            UUID loanId = view.target().loanDocument() == null
                    ? null
                    : view.target().loanDocument().id();
            result.add(new ReleasedAllocation(
                    a.id(),
                    a.projectId(),
                    view.target().project() == null
                            ? null
                            : view.target().project().projectCode(),
                    view.target().project() == null
                            ? null
                            : view.target().project().projectName(),
                    loanId,
                    loanId == null ? null : loanNumbers.of(List.of(loanId)).get(loanId),
                    view.product().id(),
                    view.product().itemCode(),
                    view.product().productName(),
                    view.product().unit(),
                    released));
        }
        return result;
    }

    @Override
    public boolean anyActiveInProject(UUID projectId) {
        return queries.anyActiveInProject(projectId);
    }
}
