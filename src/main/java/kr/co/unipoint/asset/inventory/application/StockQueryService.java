package kr.co.unipoint.asset.inventory.application;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import kr.co.unipoint.asset.admin.api.ReviewRequests;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.SerialEquipments;
import kr.co.unipoint.asset.inventory.api.StockAllocations;
import kr.co.unipoint.asset.inventory.application.Refs.ProductRef;
import kr.co.unipoint.asset.inventory.application.Refs.ProjectRef;
import kr.co.unipoint.asset.inventory.application.Refs.ReleasedAllocationRef;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 재고 목록, 처리 묶음 목록·상세 (API 목록 "재고 목록", "처리 묶음 …"). 현재 재고 테이블과 원장을 그대로 읽는다(INV-01). */
@Service
public class StockQueryService {

    private final InventoryQueries queries;
    private final SerialEquipments equipments;
    private final ObjectProvider<StockAllocations> allocations;
    private final ReviewRequests reviews;

    StockQueryService(
            InventoryQueries queries,
            SerialEquipments equipments,
            ObjectProvider<StockAllocations> allocations,
            ReviewRequests reviews) {
        this.queries = queries;
        this.equipments = equipments;
        this.allocations = allocations;
        this.reviews = reviews;
    }

    /** 제품별로 묶으면 페이지 제품들의 배정·배정 가능 수량을 allocation에 한 번에 묻는다(필터와 상관없이 제품 전체 기준). */
    @Transactional(readOnly = true)
    public Page<StockBalanceView> stock(StockFilter filter, StockGrouping grouping, Pageable pageable) {
        Page<StockBalanceView> page = queries.findStock(filter, grouping, pageable);
        StockAllocations found = allocations.getIfAvailable();
        if (grouping != StockGrouping.PRODUCT || found == null || page.isEmpty()) {
            return page;
        }
        Map<UUID, StockAllocations.ProductAllocation> allocation = found.allocationByProduct(
                page.stream().map(v -> v.product().id()).toList());
        return page.map(v -> v.withAllocation(allocation));
    }

    @Transactional(readOnly = true)
    public Page<StockTransactionView> transactions(TransactionFilter filter, Pageable pageable) {
        return queries.findTransactions(filter, pageable);
    }

    /** 줄마다 한 행. 페이지의 장비 시리얼은 장비 모듈에 한 번에 묻는다. */
    @Transactional(readOnly = true)
    public Page<StockTransactionLineView> lines(TransactionFilter filter, Pageable pageable) {
        Page<StockTransactionLineView> page = queries.findTransactionLines(filter, pageable);
        List<UUID> equipmentIds = page.stream()
                .map(row -> row.line().equipment())
                .filter(Objects::nonNull)
                .map(Refs.EquipmentRef::id)
                .distinct()
                .toList();
        Map<UUID, String> serials = equipmentIds.isEmpty() ? Map.of() : equipments.serialsOf(equipmentIds);
        return page.map(row -> row.withSerial(serials));
    }

    /**
     * 줄 번호 순서로 줄을 붙인다. 장비 시리얼은 장비 모듈에, 자동으로 풀린 배정은 배정 모듈에, 승인·확인 요청 결과(폐기·발주 외 입고)는 admin에 묻는다. 없으면
     * 404.
     */
    @Transactional(readOnly = true)
    public StockTransactionView transaction(UUID id) {
        StockTransactionView view =
                queries.findTransaction(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        List<LedgerLineView> lines = queries.findLines(id);
        List<UUID> equipmentIds = lines.stream()
                .map(LedgerLineView::equipment)
                .filter(Objects::nonNull)
                .map(Refs.EquipmentRef::id)
                .distinct()
                .toList();
        Map<UUID, String> serials = equipmentIds.isEmpty() ? Map.of() : equipments.serialsOf(equipmentIds);
        StockAllocations found = allocations.getIfAvailable();
        List<ReleasedAllocationRef> released = found == null
                ? List.of()
                : found.releasedBy(id).stream()
                        .map(r -> new ReleasedAllocationRef(
                                r.id(),
                                new ProjectRef(r.projectId(), r.projectCode(), r.projectName()),
                                new ProductRef(r.productId(), r.itemCode(), r.productName()),
                                r.quantity()))
                        .toList();
        return view.withLines(lines, serials)
                .withReleased(released)
                .withReviews(reviews.latestByTarget(ReviewRequests.TARGET_STOCK_TRANSACTION, id));
    }
}
