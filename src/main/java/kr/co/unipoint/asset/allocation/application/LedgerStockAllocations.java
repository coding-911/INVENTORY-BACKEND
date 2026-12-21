package kr.co.unipoint.asset.allocation.application;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.allocation.domain.Allocation;
import kr.co.unipoint.asset.allocation.domain.AllocationAction;
import kr.co.unipoint.asset.allocation.domain.AllocationEvent;
import kr.co.unipoint.asset.allocation.domain.AllocationEventRepository;
import kr.co.unipoint.asset.allocation.domain.AllocationRepository;
import kr.co.unipoint.asset.allocation.domain.AllocationSource;
import kr.co.unipoint.asset.allocation.domain.AllocationStatus;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.OwnedProduct;
import kr.co.unipoint.asset.inventory.api.StockAllocations;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.project.api.ProjectLookup;
import org.springframework.stereotype.Component;

/**
 * {@link StockAllocations} 구현 (INV-35·36·81, #88). 원장을 쓰는 처리의 트랜잭션 안에서 불린다. 전환은 전환 전 배정을 그만큼 소진하고 전환 뒤 배정을
 * 새로 만든다({@link Allocation#convertOut}). 전환·소진 이력은 재고 처리 묶음을 가리켜, 처리 취소가 그 묶음으로 되돌린다.
 */
@Component
class LedgerStockAllocations implements StockAllocations {

    private static final String UNUSABLE_RECEIPT = "불량·수리 중으로 입고";
    private static final String INSPECTION_SHORTAGE = "검수 대기 재고가 줄어듦(검수 불량 등)";

    private final AllocationRepository allocations;
    private final AllocationEventRepository events;
    private final AllocationQueries queries;
    private final AllocationReleases releases;
    private final ProjectLookup projects;
    private final LoanNumbers loanNumbers;

    LedgerStockAllocations(
            AllocationRepository allocations,
            AllocationEventRepository events,
            AllocationQueries queries,
            AllocationReleases releases,
            ProjectLookup projects,
            LoanNumbers loanNumbers) {
        this.allocations = allocations;
        this.events = events;
        this.queries = queries;
        this.releases = releases;
        this.projects = projects;
        this.loanNumbers = loanNumbers;
    }

    @Override
    public Map<UUID, ProductAllocation> allocationByProduct(Collection<UUID> productIds) {
        return productIds.isEmpty() ? Map.of() : queries.allocationByProduct(productIds);
    }

    /** 장비 배정 → 수량 배정 순서로 소진하고 이력(CONSUME)을 남긴다. 배정 행은 id 순서로 잠근다. */
    @Override
    public void consumeForIssue(UUID projectId, List<IssuedStock> lines, UUID transactionId, UUID actorId) {
        consume(
                a -> projectId.equals(a.projectId()),
                productIds -> allocations.lockActiveQuantity(projectId, productIds),
                lines,
                transactionId,
                actorId);
    }

    @Override
    public void consumeForLoanRepay(UUID loanDocumentId, List<IssuedStock> lines, UUID transactionId, UUID actorId) {
        consume(
                a -> loanDocumentId.equals(a.loanDocumentId()),
                productIds -> allocations.lockActiveLoanQuantity(loanDocumentId, productIds),
                lines,
                transactionId,
                actorId);
    }

    private void consume(
            Predicate<Allocation> ours,
            Function<Set<UUID>, List<Allocation>> quantityAllocations,
            List<IssuedStock> lines,
            UUID transactionId,
            UUID actorId) {
        Map<UUID, OwnedProduct> ownedByEquipment = new HashMap<>();
        Map<OwnedProduct, Integer> need = new HashMap<>();
        for (IssuedStock line : lines) {
            need.merge(line.owned(), line.quantity(), Integer::sum);
            line.equipmentIds().forEach(id -> ownedByEquipment.put(id, line.owned()));
        }
        List<AllocationEvent> log = new ArrayList<>();
        if (!ownedByEquipment.isEmpty()) {
            for (Allocation a : allocations.lockActiveByEquipment(ownedByEquipment.keySet())) {
                if (!ours.test(a)) {
                    Map<String, Object> details = new LinkedHashMap<>();
                    details.put("equipmentId", a.equipmentId());
                    details.put("allocationId", a.id());
                    details.put("projectId", a.projectId());
                    details.put("loanDocumentId", a.loanDocumentId());
                    throw new BusinessException(ErrorCode.ALLOCATED_TO_OTHER_PROJECT, null, "INV-35", details);
                }
                log.add(a.consume(a.remainingQuantity(), actorId).inTransaction(transactionId));
                need.merge(ownedByEquipment.get(a.equipmentId()), -1, Integer::sum);
            }
        }
        Set<UUID> productIds = need.entrySet().stream()
                .filter(e -> e.getValue() > 0)
                .map(e -> e.getKey().productId())
                .collect(Collectors.toSet());
        if (!productIds.isEmpty()) {
            for (Allocation a : quantityAllocations.apply(productIds)) {
                int left = need.getOrDefault(a.owned(), 0);
                if (left > 0) {
                    int used = Math.min(left, a.remainingQuantity());
                    log.add(a.consume(used, actorId).inTransaction(transactionId));
                    need.put(a.owned(), left - used);
                }
            }
        }
        if (!log.isEmpty()) {
            events.saveAllAndFlush(log);
        }
    }

    /** 발주 품목 id 순서로 그 품목의 예정 배정을 잠근다. 정상·검수 대기로 받은 수량은 먼저 만든 것부터 전환, 불량·수리 중은 나중에 만든 것부터 푼다. */
    @Override
    public void convertReceipt(UUID transactionId, List<ReceivedStock> lines, UUID actorId) {
        Map<UUID, Map<StockCondition, Integer>> byLine = new TreeMap<>();
        for (ReceivedStock line : lines) {
            byLine.computeIfAbsent(line.tradeLineId(), k -> new EnumMap<>(StockCondition.class))
                    .merge(line.condition(), line.quantity(), Integer::sum);
        }
        for (Map.Entry<UUID, Map<StockCondition, Integer>> e : byLine.entrySet()) {
            List<Allocation> planned = allocations.lockActivePlanned(e.getKey());
            if (planned.isEmpty()) {
                continue;
            }
            Map<StockCondition, Integer> received = e.getValue();
            convert(
                    planned,
                    received.getOrDefault(StockCondition.AVAILABLE, 0),
                    AllocationSource.STOCK,
                    transactionId,
                    actorId);
            convert(
                    planned,
                    received.getOrDefault(StockCondition.INSPECTION, 0),
                    AllocationSource.RECEIVED,
                    transactionId,
                    actorId);
            int unusable = received.getOrDefault(StockCondition.DEFECTIVE, 0)
                    + received.getOrDefault(StockCondition.IN_REPAIR, 0);
            for (Allocation a : planned.reversed()) {
                if (unusable <= 0) {
                    break;
                }
                unusable -= releases.release(a, unusable, UNUSABLE_RECEIPT, transactionId, actorId);
            }
        }
    }

    @Override
    public void convertInspected(UUID transactionId, Map<UUID, Integer> normalByProduct, UUID actorId) {
        List<Allocation> received = allocations.lockActiveReceived(normalByProduct.keySet());
        for (Map.Entry<UUID, Integer> e : normalByProduct.entrySet()) {
            List<Allocation> ofProduct = received.stream()
                    .filter(a -> a.productId().equals(e.getKey()))
                    .toList();
            convert(ofProduct, e.getValue(), AllocationSource.STOCK, transactionId, actorId);
        }
    }

    @Override
    public void lockReceived(Collection<UUID> productIds) {
        allocations.lockActiveReceived(productIds);
    }

    /** 나중에 만든 검수 대기 배정부터 모자란 만큼 푼다(INV-81). */
    @Override
    public void releaseUncoveredReceived(Map<UUID, Integer> inspectionAfter, UUID transactionId, UUID actorId) {
        List<Allocation> received = allocations.lockActiveReceived(inspectionAfter.keySet());
        for (Map.Entry<UUID, Integer> e : inspectionAfter.entrySet()) {
            List<Allocation> ofProduct = received.stream()
                    .filter(a -> a.productId().equals(e.getKey()))
                    .toList();
            int excess =
                    ofProduct.stream().mapToInt(Allocation::remainingQuantity).sum() - Math.max(0, e.getValue());
            for (Allocation a : ofProduct.reversed()) {
                if (excess <= 0) {
                    break;
                }
                excess -= releases.release(a, excess, INSPECTION_SHORTAGE, transactionId, actorId);
            }
        }
    }

    /**
     * 전환 되돌리기: 그 묶음의 전환(전환 뒤 배정 쪽 이력)을 나중 것부터, 취소하는 제품·상태의 수량과 전환 뒤 배정의 남은 수량 안에서 되돌린다.
     * 전환 전 배정이 해제됐으면 그쪽은 그대로 둔다. 소진 되돌리기: 그 묶음이 소진한 수량을 진행 중인 프로젝트의 해제되지 않은 배정에 돌려준다.
     */
    @Override
    public void revertForReversal(UUID transactionId, List<ReversedStock> reversed, UUID actorId) {
        List<AllocationEvent> conversions =
                events.findByTransactionIdAndActionOrderByActedAtAscIdAsc(transactionId, AllocationAction.CONVERT);
        List<AllocationEvent> consumptions =
                events.findByTransactionIdAndActionOrderByActedAtAscIdAsc(transactionId, AllocationAction.CONSUME);
        if (conversions.isEmpty() && consumptions.isEmpty()) {
            return;
        }
        Set<UUID> ids = new TreeSet<>();
        conversions.forEach(ev -> {
            ids.add(ev.allocationId());
            ids.add(ev.relatedAllocationId());
        });
        consumptions.forEach(ev -> ids.add(ev.allocationId()));
        Map<UUID, Allocation> byId =
                allocations.lockAll(ids).stream().collect(Collectors.toMap(Allocation::id, a -> a));
        List<AllocationEvent> log = new ArrayList<>();

        Map<String, Integer> limit = new HashMap<>();
        reversed.forEach(r -> limit.merge(r.productId() + ":" + r.condition(), r.quantity(), Integer::sum));
        Map<UUID, Integer> netByTarget = new TreeMap<>(Comparator.reverseOrder());
        Map<UUID, UUID> sourceOf = new HashMap<>();
        for (AllocationEvent ev : conversions) {
            if (isTarget(byId.get(ev.allocationId()), byId.get(ev.relatedAllocationId()))) {
                netByTarget.merge(ev.allocationId(), ev.quantity(), Integer::sum);
                sourceOf.put(ev.allocationId(), ev.relatedAllocationId());
            }
        }
        netByTarget.forEach((targetId, net) -> {
            Allocation target = byId.get(targetId);
            Allocation source = byId.get(sourceOf.get(targetId));
            String key = target.productId() + ":"
                    + (target.sourceType() == AllocationSource.STOCK
                            ? StockCondition.AVAILABLE
                            : StockCondition.INSPECTION);
            int reverting = Math.min(net, Math.min(limit.getOrDefault(key, 0), target.remainingQuantity()));
            if (reverting <= 0) {
                return;
            }
            target.revertIn(reverting, actorId);
            List<AllocationEvent> pair =
                    AllocationEvent.converted(source.id(), target.id(), -reverting, null, transactionId, actorId);
            if (source.status() != AllocationStatus.RELEASED) {
                source.restore(reverting, actorId);
                log.addAll(pair);
            } else {
                log.add(pair.get(1)); // 해제된 전환 전 배정은 소진 수량이 그대로라 그쪽 이력은 남기지 않는다(점검 C10)
            }
            limit.put(key, limit.get(key) - reverting);
        });

        Map<UUID, Integer> consumed = new TreeMap<>();
        consumptions.forEach(ev -> consumed.merge(ev.allocationId(), ev.quantity(), Integer::sum));
        Map<UUID, Boolean> activeProject = new HashMap<>();
        consumed.forEach((id, net) -> {
            Allocation a = byId.get(id);
            if (net <= 0 || a.status() == AllocationStatus.RELEASED || net > a.consumedQuantity()) {
                return;
            }
            // 차입 상환 배정은 정산을 취소하면 차입이 다시 진행 중이 되므로 늘 되돌린다
            boolean active = a.loanDocumentId() != null
                    || a.projectId() != null
                            && activeProject.computeIfAbsent(
                                    a.projectId(),
                                    p -> projects.lockState(p)
                                            .map(state -> "ACTIVE".equals(state.status()))
                                            .orElse(false));
            if (active) {
                a.restore(net, actorId);
                log.add(AllocationEvent.of(a.id(), AllocationAction.CONSUME, -net, null, actorId)
                        .inTransaction(transactionId));
            }
        });
        byId.values().forEach(allocations::saveAndFlush);
        if (!log.isEmpty()) {
            events.saveAllAndFlush(log);
        }
    }

    @Override
    public List<TransactionAllocation> allocationsOf(UUID transactionId) {
        List<TransactionAllocation> found = queries.allocationsOf(transactionId);
        Map<UUID, String> loanNos = loanNumbers.of(
                found.stream().map(TransactionAllocation::loanDocumentId).toList());
        return loanNos.isEmpty()
                ? found
                : found.stream()
                        .map(a -> a.loanDocumentId() == null ? a : a.withLoanNo(loanNos.get(a.loanDocumentId())))
                        .toList();
    }

    /** 전환은 예정 → 검수 대기 → 보유 방향으로만 하므로 출처가 더 뒤인 쪽이 전환 뒤 배정이다. */
    private static boolean isTarget(Allocation self, Allocation related) {
        return stage(self) > stage(related);
    }

    private static int stage(Allocation a) {
        return switch (a.sourceType()) {
            case PLANNED -> 0;
            case RECEIVED -> 1;
            case STOCK -> 2;
        };
    }

    /** 먼저 만든 배정부터 {@code quantity}만큼 {@code to} 출처로 전환한다. */
    private void convert(List<Allocation> from, int quantity, AllocationSource to, UUID transactionId, UUID actorId) {
        int left = quantity;
        List<AllocationEvent> log = new ArrayList<>();
        for (Allocation a : from) {
            if (left <= 0) {
                break;
            }
            int converting = Math.min(left, a.remainingQuantity());
            if (converting <= 0) {
                continue;
            }
            Allocation target = a.convertOut(converting, to, actorId);
            allocations.saveAndFlush(a);
            Allocation saved = allocations.saveAndFlush(target);
            log.addAll(AllocationEvent.converted(a.id(), saved.id(), converting, null, transactionId, actorId));
            left -= converting;
        }
        if (!log.isEmpty()) {
            events.saveAllAndFlush(log);
        }
    }

    @Override
    public void checkCovered(Map<OwnedProduct, Integer> availableAfter, boolean issuing) {
        for (Map.Entry<OwnedProduct, Integer> e : availableAfter.entrySet()) {
            List<Allocation> active = allocations.findActiveStock(e.getKey());
            int allocated =
                    active.stream().mapToInt(Allocation::remainingQuantity).sum();
            if (allocated > e.getValue()) {
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("productId", e.getKey().productId());
                details.put("ownerType", e.getKey().ownerType());
                details.put("ownerPartnerId", e.getKey().ownerPartnerId());
                details.put("availableQuantity", e.getValue());
                details.put("allocatedQuantity", allocated);
                details.put("allocations", summaries(active));
                throw new BusinessException(
                        issuing ? ErrorCode.ALLOCATED_TO_OTHER_PROJECT : ErrorCode.ALLOCATION_SHORTAGE,
                        null,
                        issuing ? "INV-35" : "INV-36",
                        details);
            }
        }
    }

    @Override
    public void checkEquipmentLeaving(Collection<UUID> equipmentIds) {
        List<Allocation> active = allocations.findActiveByEquipment(equipmentIds);
        if (!active.isEmpty()) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put(
                    "equipmentIds", active.stream().map(Allocation::equipmentId).toList());
            details.put("allocations", summaries(active));
            throw new BusinessException(ErrorCode.ALLOCATION_SHORTAGE, "배정된 장비입니다. 배정을 먼저 풀어 주세요", "INV-36", details);
        }
    }

    /** 오류 {@code details}의 걸린 배정. */
    private static List<Map<String, Object>> summaries(List<Allocation> list) {
        return list.stream()
                .map(a -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", a.id());
                    m.put("projectId", a.projectId());
                    m.put("loanDocumentId", a.loanDocumentId());
                    m.put("equipmentId", a.equipmentId());
                    m.put("remainingQuantity", a.remainingQuantity());
                    return m;
                })
                .toList();
    }
}
