package kr.co.unipoint.asset.allocation.application;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.allocation.api.LoanRepayTargets;
import kr.co.unipoint.asset.allocation.domain.Allocation;
import kr.co.unipoint.asset.allocation.domain.AllocationAction;
import kr.co.unipoint.asset.allocation.domain.AllocationEvent;
import kr.co.unipoint.asset.allocation.domain.AllocationEventRepository;
import kr.co.unipoint.asset.allocation.domain.AllocationRepository;
import kr.co.unipoint.asset.allocation.domain.AllocationSource;
import kr.co.unipoint.asset.allocation.domain.AllocationTarget;
import kr.co.unipoint.asset.allocation.domain.AllocationTargetKey;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.AllocatableStock;
import kr.co.unipoint.asset.inventory.api.AllocatableStock.StockedEquipment;
import kr.co.unipoint.asset.inventory.api.OwnedProduct;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.product.api.ProductLookup;
import kr.co.unipoint.asset.product.api.ProductSnapshot;
import kr.co.unipoint.asset.project.api.ProjectLookup;
import kr.co.unipoint.asset.project.api.ProjectLookup.ProjectState;
import kr.co.unipoint.asset.project.api.TradeFulfillments;
import kr.co.unipoint.asset.project.api.TradeFulfillments.FulfillmentDocument;
import kr.co.unipoint.asset.project.api.TradeFulfillments.FulfillmentLine;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 보유 재고 배정과 발주 예정 배정 (API 목록 "배정 …", INV-24·35·37·38, #88). 배정 가능 수량 = 그 제품·소유의 자사 창고 정상 재고 − 활성 보유 배정의 남은 수량. 늘리는 처리는 그
 * 재고 행을 모두 잠근 뒤 보므로 동시에 하면 한 사람만 성공한다. 잠금 순서: 배정 → 프로젝트·제품(공유) → 재고 행 → 장비. 배정이 바뀌어도 원장은 쓰지 않는다.
 */
@Service
public class AllocationService {

    private static final String EQUIPMENT_UNIQUE = "ux_allocations_active_equipment";
    private static final int MIN_SERIAL_LENGTH = 3;

    private final AllocationRepository allocations;
    private final AllocationEventRepository events;
    private final AllocationQueries queries;
    private final AllocatableStock stock;
    private final ProjectLookup projects;
    private final ProductLookup products;
    private final TradeFulfillments tradeDocuments;
    private final ObjectProvider<LoanRepayTargets> loans;

    AllocationService(
            AllocationRepository allocations,
            AllocationEventRepository events,
            AllocationQueries queries,
            AllocatableStock stock,
            ProjectLookup projects,
            ProductLookup products,
            TradeFulfillments tradeDocuments,
            ObjectProvider<LoanRepayTargets> loans) {
        this.loans = loans;
        this.allocations = allocations;
        this.events = events;
        this.queries = queries;
        this.stock = stock;
        this.projects = projects;
        this.products = products;
        this.tradeDocuments = tradeDocuments;
    }

    @Transactional(readOnly = true)
    public Page<AllocationView> list(AllocationFilter filter, Pageable pageable) {
        Page<AllocationView> page = queries.findPage(filter, pageable);
        Map<UUID, String> loanNos = loanNos(page.getContent());
        return page.map(view -> view.withLoanNos(loanNos));
    }

    @Transactional(readOnly = true)
    public AllocationSummary summary(AllocationFilter filter) {
        return queries.summary(filter);
    }

    /** 이력을 붙인다. 없으면 404. */
    @Transactional(readOnly = true)
    public AllocationView get(UUID id) {
        AllocationView view = read(id).withEvents(queries.findEvents(id));
        return view.withLoanNos(loanNos(List.of(view)));
    }

    @Transactional(readOnly = true)
    public AvailableView available(UUID productId, OwnerType ownerType, UUID ownerPartnerId) {
        return queries.findAvailable(productId, ownerType, ownerPartnerId);
    }

    /**
     * 배정할 수 있는 장비(장비 후보). 시리얼 검색어는 3자 이상이어야 시리얼 인덱스(pg_trgm)를 타므로 1~2자면 400 {@code VALIDATION_FAILED}(장비 목록과
     * 같음).
     */
    @Transactional(readOnly = true)
    public Page<AvailableView.Equipment> availableEquipment(
            UUID productId, OwnerType ownerType, UUID ownerPartnerId, String serialNo, Pageable pageable) {
        String serial = serialNo == null || serialNo.isBlank() ? null : serialNo.strip();
        if (serial != null && serial.codePointCount(0, serial.length()) < MIN_SERIAL_LENGTH) {
            throw BusinessException.invalidField("serialNo", "SIZE", "시리얼은 3자 이상 넣어 주세요");
        }
        return queries.findAvailableEquipment(productId, ownerType, ownerPartnerId, serial, pageable);
    }

    /**
     * 보유 재고 배정. 검사 순서: 수량·장비(400) → 대상(프로젝트·차입 문서 중 하나만 400, 프로젝트 없음·스탁·진행 중 아님 400, 차입 문서 없음 400·① 방식의
     * 진행 중인 차입이 아님 {@code LOAN_STATE_INVALID}) → 제품(없음 400, 사용 중지 {@code PRODUCT_INACTIVE}) → 실사
     * 잠금({@code STOCK_COUNT_LOCKED}) → 장비 배정이면 장비(자사 창고 정상 재고가 아님 {@code EQUIPMENT_STATE_INVALID}, 다른 활성 배정 {@code
     * EQUIPMENT_ALREADY_ALLOCATED}) → 배정 가능 수량({@code ALLOCATION_EXCEEDS_AVAILABLE}).
     */
    @Transactional
    public UUID allocate(AllocateCommand command, UUID actorId) {
        if (command.equipmentId() == null && command.quantity() == null) {
            throw BusinessException.invalidField("quantity", "REQUIRED", "수량이나 장비를 골라 주세요");
        }
        if (command.equipmentId() != null && command.quantity() != null && command.quantity() != 1) {
            throw BusinessException.invalidField("quantity", "EQUIPMENT_UNIT", "장비 배정은 수량이 1입니다");
        }
        AllocationTargetKey target = target(command.projectId(), command.loanDocumentId());
        ProductSnapshot product =
                products.lockForStock(List.of(command.productId())).get(command.productId());
        if (product == null) {
            throw BusinessException.invalidField("productId", "NOT_FOUND", "없는 제품입니다");
        }
        if (!product.active()) {
            throw new BusinessException(ErrorCode.PRODUCT_INACTIVE, null, "INV-70", null);
        }
        Allocation allocation = command.equipmentId() != null
                ? equipmentAllocation(command, target, product, actorId)
                : quantityAllocation(command, target, actorId);
        if (target.type() == AllocationTarget.LOAN_REPAY && allocation.owned().ownerType() != OwnerType.OWN) {
            throw BusinessException.invalidField("ownerType", "OWN_ONLY", "차입 상환은 자사 소유 재고로 배정합니다");
        }
        Allocation saved = save(allocation);
        events.saveAndFlush(AllocationEvent.of(saved.id(), AllocationAction.ALLOCATE, saved.quantity(), null, actorId));
        return saved.id();
    }

    /**
     * 발주 예정 물량 배정(#88). 대상은 프로젝트나 차입 상환 중 하나. 품목의 활성 예정 배정 합계 + 요청 수량 ≤ 발주 잔량(수량 − 기준일 이전 처리 − 처리 − 마감). 문서 행을 잠가 입고·잔량 마감·다른 예정
     * 배정과 차례를 맞춘다(잠금 순서: 프로젝트(공유)·차입 문서 → 문서 → 제품(공유)). 검사 순서: 대상(보유 배정과 같다) → 품목(없음 400) → 문서(매출 {@code
     * TRADE_LINE_MISMATCH}, 확정 아님 {@code TRADE_DOCUMENT_STATE_INVALID}) → 품목(직납 {@code TRADE_LINE_MISMATCH}, 잔량 마감 {@code
     * TRADE_LINE_CLOSED}) → 제품(사용 중지 {@code PRODUCT_INACTIVE}) → 발주 잔량({@code ALLOCATION_EXCEEDS_REMAINING}).
     */
    @Transactional
    public UUID allocatePlanned(
            UUID projectId, UUID loanDocumentId, UUID tradeLineId, int quantity, String note, UUID actorId) {
        AllocationTargetKey target = target(projectId, loanDocumentId);
        FulfillmentDocument document = tradeDocuments
                .lockByLine(tradeLineId)
                .orElseThrow(() -> BusinessException.invalidField("sourceTradeLineId", "NOT_FOUND", "없는 품목입니다"));
        FulfillmentLine line = document.lines().stream()
                .filter(l -> l.id().equals(tradeLineId))
                .findFirst()
                .orElseThrow(() -> BusinessException.invalidField("sourceTradeLineId", "NOT_FOUND", "없는 품목입니다"));
        Map<String, Object> lineRef = Map.of("tradeLineId", tradeLineId, "lineNo", line.lineNo());
        if ("SALES".equals(document.tradeType())) {
            throw new BusinessException(
                    ErrorCode.TRADE_LINE_MISMATCH, "매입·선발주 문서의 품목만 예정 배정할 수 있습니다", "INV-38", lineRef);
        }
        if (!"CONFIRMED".equals(document.status())) {
            throw new BusinessException(
                    ErrorCode.TRADE_DOCUMENT_STATE_INVALID,
                    "확정된 문서의 품목만 예정 배정할 수 있습니다",
                    null,
                    Map.of("tradeDocumentId", document.id(), "status", document.status()));
        }
        if (line.direct()) {
            throw new BusinessException(ErrorCode.TRADE_LINE_MISMATCH, "직납 품목은 예정 배정하지 않습니다", "INV-27", lineRef);
        }
        if (line.closed()) {
            throw new BusinessException(ErrorCode.TRADE_LINE_CLOSED, "잔량 마감된 품목입니다", "INV-28", lineRef);
        }
        ProductSnapshot product =
                products.lockForStock(List.of(line.productId())).get(line.productId());
        if (product == null || !product.active()) {
            throw new BusinessException(
                    ErrorCode.PRODUCT_INACTIVE, null, "INV-70", Map.of("productId", line.productId()));
        }
        int planned = queries.plannedByLine(List.of(tradeLineId)).getOrDefault(tradeLineId, 0);
        int plannable = Math.max(0, line.remaining() - planned);
        if (quantity > plannable) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("tradeLineId", tradeLineId);
            details.put("lineNo", line.lineNo());
            details.put("remainingQuantity", line.remaining());
            details.put("plannedQuantity", planned);
            details.put("plannableQuantity", plannable);
            details.put("requested", quantity);
            throw new BusinessException(ErrorCode.ALLOCATION_EXCEEDS_REMAINING, null, "#88", details);
        }
        Allocation saved = allocations.saveAndFlush(
                Allocation.ofPlanned(target, line.productId(), tradeLineId, quantity, note, actorId));
        events.saveAndFlush(AllocationEvent.of(saved.id(), AllocationAction.ALLOCATE, quantity, null, actorId));
        return saved.id();
    }

    /**
     * 수량·비고 바꾸기. 검사 순서: 없음 404 → version → 활성({@code ALLOCATION_STATE_INVALID}) → 늘리면 실사 잠금·배정 가능 수량, 줄이면 소진 수량(400,
     * INV-37). 장비 배정의 수량은 바꿀 수 없다(400).
     */
    @Transactional
    public AllocationView change(UUID id, int version, Integer quantity, String note, String reason, UUID actorId) {
        Allocation allocation = find(id);
        allocation.checkVersion(version);
        allocation.checkActive();
        if (quantity != null && quantity > allocation.quantity() && allocation.equipmentId() == null) {
            if (allocation.sourceType() != AllocationSource.STOCK) {
                throw BusinessException.invalidField("quantity", "NOT_STOCK", "보유 재고 배정만 늘릴 수 있습니다");
            }
            OwnedProduct owned = allocation.owned();
            checkAvailable(owned, stock.lockAvailable(owned), quantity - allocation.quantity());
        }
        AllocationEvent event = allocation.change(quantity, note, reason, actorId);
        allocations.saveAndFlush(allocation);
        if (event != null) {
            events.saveAndFlush(event);
        }
        return read(id);
    }

    /**
     * 다른 프로젝트·차입 상환으로 옮기기: 원래 배정에서 {@code quantity}(없으면 남은 전부)만큼 풀고 같은 출처·소유·장비로 새 배정을 만든다. 배정 가능 수량은
     * 바뀌지 않는다. 검사 순서: 없음 404 → version → 활성 → 대상(보유 배정과 같다, 지금 대상과 같음 400, 차입 상환은 자사 소유만 400) → 수량(남은 수량 초과
     * 400).
     */
    @Transactional
    public Moved move(
            UUID id, int version, UUID projectId, UUID loanDocumentId, Integer quantity, String reason, UUID actorId) {
        Allocation from = find(id);
        from.checkVersion(version);
        from.checkActive();
        AllocationTargetKey target = target(projectId, loanDocumentId);
        if (target.equals(from.target())) {
            throw BusinessException.invalidField(
                    projectId != null ? "projectId" : "loanDocumentId", "SAME_TARGET", "지금 배정된 대상입니다");
        }
        if (target.type() == AllocationTarget.LOAN_REPAY && from.owned().ownerType() == OwnerType.THIRD_PARTY) {
            throw BusinessException.invalidField("loanDocumentId", "OWN_ONLY", "차입 상환은 자사 소유 재고로 배정합니다");
        }
        int moving = quantity == null ? from.remainingQuantity() : quantity;
        from.moveOut(moving, actorId);
        // 장비 배정은 원래 배정을 먼저 풀어야 활성 장비 배정 유니크 인덱스에 걸리지 않는다
        allocations.saveAndFlush(from);
        Allocation to = save(from.copyTo(target, moving, actorId));
        events.saveAllAndFlush(AllocationEvent.moved(from.id(), to.id(), moving, reason, actorId));
        return new Moved(from.id(), to.id());
    }

    /** @param fromId 원래 배정 @param toId 새 배정 */
    public record Moved(UUID fromId, UUID toId) {}

    /** 남은 수량을 풀어 해제한다. 소진된 수량은 그대로 남는다. 검사 순서: 없음 404 → version → 활성. */
    @Transactional
    public AllocationView release(UUID id, int version, String reason, UUID actorId) {
        Allocation allocation = find(id);
        allocation.checkVersion(version);
        AllocationEvent event = allocation.release(reason, actorId);
        allocations.saveAndFlush(allocation);
        events.saveAndFlush(event);
        return read(id);
    }

    private Allocation quantityAllocation(AllocateCommand command, AllocationTargetKey target, UUID actorId) {
        if (command.ownerType() == null) {
            throw BusinessException.invalidField("ownerType", "REQUIRED", "소유 구분을 골라 주세요");
        }
        if ((command.ownerType() == OwnerType.OWN) != (command.ownerPartnerId() == null)) {
            throw BusinessException.invalidField(
                    "ownerPartnerId", "OWNER_RULE", "타사 소유는 소유 업체가 필요하고, 자사 소유는 소유 업체가 없습니다");
        }
        OwnedProduct owned = new OwnedProduct(command.productId(), command.ownerType(), command.ownerPartnerId());
        checkAvailable(owned, stock.lockAvailable(owned), command.quantity());
        return Allocation.ofStock(target, owned, null, command.quantity(), command.note(), actorId);
    }

    /** 장비의 소유를 쓴다. 요청의 소유 칸은 보지 않는다. */
    private Allocation equipmentAllocation(
            AllocateCommand command, AllocationTargetKey target, ProductSnapshot product, UUID actorId) {
        if (!product.serialManaged()) {
            throw BusinessException.invalidField("equipmentId", "NOT_SERIAL_MANAGED", "시리얼 관리 제품이 아닙니다");
        }
        UUID equipmentId = command.equipmentId();
        StockedEquipment equipment = stock.lockEquipment(equipmentId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.EQUIPMENT_STATE_INVALID,
                        "자사 창고 정상 재고에 있는 장비만 배정할 수 있습니다",
                        "INV-21",
                        Map.of("equipmentIds", List.of(equipmentId))));
        if (!equipment.owned().productId().equals(command.productId())) {
            throw BusinessException.invalidField("equipmentId", "PRODUCT_MISMATCH", "이 제품의 장비가 아닙니다");
        }
        List<Allocation> taken = allocations.lockActiveByEquipment(List.of(equipmentId));
        if (!taken.isEmpty()) {
            throw equipmentTaken(equipmentId, taken.getFirst().id());
        }
        checkAvailable(equipment.owned(), equipment.availableQuantity(), 1);
        return Allocation.ofStock(target, equipment.owned(), equipmentId, 1, command.note(), actorId);
    }

    /** {@code wanted}만큼 더 배정할 수 있는지. 못 하면 400 {@code ALLOCATION_EXCEEDS_AVAILABLE}, {@code details}에 최신 배정 가능 수량. */
    private void checkAvailable(OwnedProduct owned, int stockQuantity, int wanted) {
        int allocated = allocations.findActiveStock(owned).stream()
                .mapToInt(Allocation::remainingQuantity)
                .sum();
        int available = Math.max(0, stockQuantity - allocated);
        if (wanted > available) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("productId", owned.productId());
            details.put("ownerType", owned.ownerType());
            details.put("ownerPartnerId", owned.ownerPartnerId());
            details.put("availableQuantity", available);
            details.put("requested", wanted);
            throw new BusinessException(ErrorCode.ALLOCATION_EXCEEDS_AVAILABLE, null, "INV-35", details);
        }
    }

    /** 프로젝트나 차입 문서 중 하나만. 차입 문서는 loan이 보고 잠근다. */
    private AllocationTargetKey target(UUID projectId, UUID loanDocumentId) {
        if ((projectId == null) == (loanDocumentId == null)) {
            throw BusinessException.invalidField("projectId", "ONE_TARGET", "프로젝트와 차입 문서 중 하나만 고릅니다");
        }
        if (projectId != null) {
            checkProject(projectId);
            return AllocationTargetKey.project(projectId);
        }
        LoanRepayTargets loanTargets = loans.getIfAvailable();
        if (loanTargets == null) {
            throw BusinessException.invalidField("loanDocumentId", "NOT_FOUND", "없는 차입 문서입니다");
        }
        loanTargets.lockForRepay(loanDocumentId, "loanDocumentId");
        return AllocationTargetKey.loanRepay(loanDocumentId);
    }

    private Map<UUID, String> loanNos(List<AllocationView> views) {
        List<UUID> ids = views.stream()
                .flatMap(AllocationView::loanDocumentIds)
                .distinct()
                .toList();
        LoanRepayTargets loanTargets = loans.getIfAvailable();
        return ids.isEmpty() || loanTargets == null ? Map.of() : loanTargets.loanNos(ids);
    }

    /** 진행 중이고 스탁이 아닌 프로젝트만 배정 대상이 된다. 상태가 바뀌지 않게 공유 잠금한다. */
    private void checkProject(UUID projectId) {
        ProjectState project = projects.lockState(projectId)
                .orElseThrow(() -> BusinessException.invalidField("projectId", "NOT_FOUND", "없는 프로젝트입니다"));
        if (project.stock()) {
            throw BusinessException.invalidField("projectId", "STOCK_PROJECT", "스탁 프로젝트에는 배정하지 않습니다");
        }
        if (!"ACTIVE".equals(project.status())) {
            throw BusinessException.invalidField("projectId", "NOT_ACTIVE", "진행 중인 프로젝트에만 배정합니다");
        }
    }

    /** 같은 장비를 동시에 배정하면 늦은 쪽이 유니크 인덱스에 막혀 같은 오류가 된다(INV-24). */
    private Allocation save(Allocation allocation) {
        try {
            return allocations.saveAndFlush(allocation);
        } catch (DataIntegrityViolationException e) {
            if (String.valueOf(e.getMostSpecificCause().getMessage()).contains(EQUIPMENT_UNIQUE)) {
                throw equipmentTaken(allocation.equipmentId(), null);
            }
            throw e;
        }
    }

    private static BusinessException equipmentTaken(UUID equipmentId, UUID allocationId) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("equipmentId", equipmentId);
        details.put("allocationId", allocationId);
        return new BusinessException(ErrorCode.EQUIPMENT_ALREADY_ALLOCATED, null, "INV-24", details);
    }

    private Allocation find(UUID id) {
        return allocations.findForUpdate(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private AllocationView read(UUID id) {
        return queries.find(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    /**
     * 보유 재고 배정 요청.
     *
     * @param quantity 수량 배정이면 필수. 장비 배정이면 비우거나 1
     * @param equipmentId 장비 배정이면 그 장비. 소유는 장비를 따른다
     * @param loanDocumentId 차입 상환 배정이면 그 차입 문서. 프로젝트와 둘 중 하나만
     */
    public record AllocateCommand(
            UUID projectId,
            UUID loanDocumentId,
            UUID productId,
            OwnerType ownerType,
            UUID ownerPartnerId,
            Integer quantity,
            UUID equipmentId,
            String note) {}
}
