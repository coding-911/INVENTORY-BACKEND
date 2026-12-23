package kr.co.unipoint.asset.inventory.application;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.admin.api.ReviewRequests;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.SerialEquipments;
import kr.co.unipoint.asset.inventory.api.StockAllocations;
import kr.co.unipoint.asset.inventory.api.TransactionSourceLabels;
import kr.co.unipoint.asset.inventory.application.Refs.LoanDocumentRef;
import kr.co.unipoint.asset.inventory.application.Refs.ProductRef;
import kr.co.unipoint.asset.inventory.application.Refs.ProjectRef;
import kr.co.unipoint.asset.inventory.application.Refs.TransactionAllocationRef;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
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
    private final Map<String, TransactionSourceLabels> sourceLabels;

    StockQueryService(
            InventoryQueries queries,
            SerialEquipments equipments,
            ObjectProvider<StockAllocations> allocations,
            ReviewRequests reviews,
            List<TransactionSourceLabels> sourceLabels) {
        this.queries = queries;
        this.equipments = equipments;
        this.allocations = allocations;
        this.reviews = reviews;
        this.sourceLabels =
                sourceLabels.stream().collect(Collectors.toMap(TransactionSourceLabels::sourceType, l -> l));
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

    /** 지우지 않은 창고마다 한 줄. 재고가 없는 창고도 0으로 준다. */
    @Transactional(readOnly = true)
    public Page<WarehouseStockView> stockByWarehouse(String keyword, Pageable pageable) {
        return queries.findStockByWarehouse(keyword == null || keyword.isBlank() ? null : keyword.strip(), pageable);
    }

    @Transactional(readOnly = true)
    public Page<StockTransactionView> transactions(TransactionFilter filter, Pageable pageable) {
        Page<StockTransactionView> page = queries.findTransactions(filter, pageable);
        return new PageImpl<>(labeled(page.getContent()), pageable, page.getTotalElements());
    }

    /**
     * 업무 기록이 출처인 묶음에 출처 이름을 붙인다. 원래 처리·실사는 조회 SQL이 채우고, 거래 문서·프로젝트·대차는 그 모듈에 종류마다 한 번에 묻는다.
     */
    private List<StockTransactionView> labeled(List<StockTransactionView> items) {
        Map<String, List<UUID>> idsByType = items.stream()
                .filter(t -> t.source() != null
                        && t.source().label() == null
                        && t.source().id() != null)
                .filter(t -> sourceLabels.containsKey(t.source().type()))
                .collect(Collectors.groupingBy(
                        t -> t.source().type(),
                        Collectors.mapping(t -> t.source().id(), Collectors.toList())));
        if (idsByType.isEmpty()) {
            return items;
        }
        Map<String, Map<UUID, String>> labels = idsByType.entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        e -> sourceLabels
                                .get(e.getKey())
                                .labels(e.getValue().stream().distinct().toList())));
        return items.stream()
                .map(t -> t.source() == null || !labels.containsKey(t.source().type())
                        ? t
                        : t.withSourceLabel(
                                labels.get(t.source().type()).get(t.source().id())))
                .toList();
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
     * 줄 번호 순서로 줄을 붙인다. 장비 시리얼은 장비 모듈에, 소진·전환하거나 자동으로 푼 배정은 배정 모듈에, 승인·확인 요청 결과(폐기·발주 외 입고)는 admin에 묻는다. 없으면
     * 404.
     */
    @Transactional(readOnly = true)
    public StockTransactionView transaction(UUID id) {
        StockTransactionView view = labeled(List.of(
                        queries.findTransaction(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND))))
                .getFirst();
        List<LedgerLineView> lines = queries.findLines(id);
        List<UUID> equipmentIds = lines.stream()
                .map(LedgerLineView::equipment)
                .filter(Objects::nonNull)
                .map(Refs.EquipmentRef::id)
                .distinct()
                .toList();
        Map<UUID, String> serials = equipmentIds.isEmpty() ? Map.of() : equipments.serialsOf(equipmentIds);
        StockAllocations found = allocations.getIfAvailable();
        List<TransactionAllocationRef> touched = found == null
                ? List.of()
                : found.allocationsOf(id).stream()
                        .map(a -> new TransactionAllocationRef(
                                a.id(),
                                a.action(),
                                a.targetType(),
                                a.projectId() == null
                                        ? null
                                        : new ProjectRef(a.projectId(), a.projectCode(), a.projectName()),
                                a.loanDocumentId() == null ? null : new LoanDocumentRef(a.loanDocumentId(), a.loanNo()),
                                a.sourceType(),
                                a.fromSourceType(),
                                new ProductRef(a.productId(), a.itemCode(), a.productName(), a.unit()),
                                a.quantity()))
                        .toList();
        return view.withLines(lines, serials)
                .withAllocations(touched)
                .withReviews(reviews.latestByTarget(ReviewRequests.TARGET_STOCK_TRANSACTION, id));
    }
}
