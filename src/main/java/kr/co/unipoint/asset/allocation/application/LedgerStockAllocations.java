package kr.co.unipoint.asset.allocation.application;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.allocation.domain.Allocation;
import kr.co.unipoint.asset.allocation.domain.AllocationEvent;
import kr.co.unipoint.asset.allocation.domain.AllocationEventRepository;
import kr.co.unipoint.asset.allocation.domain.AllocationRepository;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.OwnedProduct;
import kr.co.unipoint.asset.inventory.api.StockAllocations;
import org.springframework.stereotype.Component;

/** {@link StockAllocations} 구현 (INV-35·36). 원장을 쓰는 처리의 트랜잭션 안에서 불린다. */
@Component
class LedgerStockAllocations implements StockAllocations {

    private final AllocationRepository allocations;
    private final AllocationEventRepository events;
    private final AllocationQueries queries;

    LedgerStockAllocations(
            AllocationRepository allocations, AllocationEventRepository events, AllocationQueries queries) {
        this.allocations = allocations;
        this.events = events;
        this.queries = queries;
    }

    @Override
    public Map<UUID, Long> allocatedByProduct(Collection<UUID> productIds) {
        return productIds.isEmpty() ? Map.of() : queries.allocatedByProduct(productIds);
    }

    /** 장비 배정 → 수량 배정 순서로 소진하고 이력(CONSUME)을 남긴다. 배정 행은 id 순서로 잠근다. */
    @Override
    public void consumeForIssue(UUID projectId, List<IssuedStock> lines, UUID actorId) {
        Map<UUID, OwnedProduct> ownedByEquipment = new HashMap<>();
        Map<OwnedProduct, Integer> need = new HashMap<>();
        for (IssuedStock line : lines) {
            need.merge(line.owned(), line.quantity(), Integer::sum);
            line.equipmentIds().forEach(id -> ownedByEquipment.put(id, line.owned()));
        }
        List<AllocationEvent> log = new ArrayList<>();
        if (!ownedByEquipment.isEmpty()) {
            for (Allocation a : allocations.lockActiveByEquipment(ownedByEquipment.keySet())) {
                if (!projectId.equals(a.projectId())) {
                    Map<String, Object> details = new LinkedHashMap<>();
                    details.put("equipmentId", a.equipmentId());
                    details.put("allocationId", a.id());
                    details.put("projectId", a.projectId());
                    throw new BusinessException(ErrorCode.ALLOCATED_TO_OTHER_PROJECT, null, "INV-35", details);
                }
                log.add(a.consume(a.remainingQuantity(), actorId));
                need.merge(ownedByEquipment.get(a.equipmentId()), -1, Integer::sum);
            }
        }
        Set<UUID> productIds = need.entrySet().stream()
                .filter(e -> e.getValue() > 0)
                .map(e -> e.getKey().productId())
                .collect(Collectors.toSet());
        if (!productIds.isEmpty()) {
            for (Allocation a : allocations.lockActiveQuantity(projectId, productIds)) {
                int left = need.getOrDefault(a.owned(), 0);
                if (left > 0) {
                    int used = Math.min(left, a.remainingQuantity());
                    log.add(a.consume(used, actorId));
                    need.put(a.owned(), left - used);
                }
            }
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
                    m.put("equipmentId", a.equipmentId());
                    m.put("remainingQuantity", a.remainingQuantity());
                    return m;
                })
                .toList();
    }
}
