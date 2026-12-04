package kr.co.unipoint.asset.inventory.web;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.IdempotencyExecutor;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.application.InspectionCommand;
import kr.co.unipoint.asset.inventory.application.InspectionService;
import kr.co.unipoint.asset.inventory.application.OpeningCommand;
import kr.co.unipoint.asset.inventory.application.OpeningService;
import kr.co.unipoint.asset.inventory.application.StockFilter;
import kr.co.unipoint.asset.inventory.application.StockGrouping;
import kr.co.unipoint.asset.inventory.application.StockQueryService;
import kr.co.unipoint.asset.inventory.application.TransferCommand;
import kr.co.unipoint.asset.inventory.application.TransferService;
import kr.co.unipoint.asset.inventory.web.request.InspectionRequest;
import kr.co.unipoint.asset.inventory.web.request.OpeningRequest;
import kr.co.unipoint.asset.inventory.web.request.TransferRequest;
import kr.co.unipoint.asset.inventory.web.response.InventoryResponseMapper;
import kr.co.unipoint.asset.inventory.web.response.StockBalanceResponse;
import kr.co.unipoint.asset.inventory.web.response.StockTransactionResponse;
import kr.co.unipoint.asset.user.api.LoginUser;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 재고 목록, 초기 재고 넣기, 위치 옮기기, 검수 판정 (API 목록 "재고 목록", "초기 재고 넣기", "위치 옮기기", "검수 판정"). 조회는 로그인한 누구나, 초기
 * 재고는 {@code STOCK_ADJUST}, 옮기기·검수 판정은 {@code STOCK_OPERATE}. 처리는 {@code Idempotency-Key}가 필수다.
 */
@RestController
@RequestMapping("/api/v1/inventory")
class StockController {

    private static final String RECORD_CORRECT = "RECORD_CORRECT";

    private final StockQueryService queryService;
    private final OpeningService openingService;
    private final TransferService transferService;
    private final InspectionService inspectionService;
    private final IdempotencyExecutor idempotency;
    private final InventoryResponseMapper mapper;

    StockController(
            StockQueryService queryService,
            OpeningService openingService,
            TransferService transferService,
            InspectionService inspectionService,
            IdempotencyExecutor idempotency,
            InventoryResponseMapper mapper) {
        this.queryService = queryService;
        this.openingService = openingService;
        this.transferService = transferService;
        this.inspectionService = inspectionService;
        this.idempotency = idempotency;
        this.mapper = mapper;
    }

    /**
     * 현재 재고 테이블을 그대로 읽는다(INV-01).
     *
     * @param stockCondition 여러 개 가능
     * @param keyword Item Code·제품명에 들어 있는 글자
     * @param includeZero 수량 0인 줄도 보일지
     * @param groupBy {@code PRODUCT}면 제품별, {@code LOCATION}이면 위치별 합계와 상태별 수량
     * @param pageable 정렬할 수 있는 항목: 묶지 않으면 itemCode, productName, locationCode, stockCondition, quantity, 제품별이면 itemCode, productName,
     *     quantity, 위치별이면 locationCode, locationName, quantity. 기본 itemCode(위치별은 locationCode)
     */
    @GetMapping("/stock")
    ApiResponse<PageResponse<StockBalanceResponse>> stock(
            @RequestParam(required = false) UUID productId,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) UUID warehouseId,
            @RequestParam(required = false) UUID locationId,
            @RequestParam(required = false) List<StockCondition> stockCondition,
            @RequestParam(required = false) OwnerType ownerType,
            @RequestParam(required = false) UUID ownerPartnerId,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "false") boolean includeZero,
            @RequestParam(defaultValue = "NONE") StockGrouping groupBy,
            @ParameterObject Pageable pageable) {
        StockFilter filter = new StockFilter(
                productId,
                categoryId,
                warehouseId,
                locationId,
                stockCondition,
                ownerType,
                ownerPartnerId,
                keyword,
                includeZero);
        return ApiResponse.ok(
                PageResponse.from(queryService.stock(filter, groupBy, pageable).map(mapper::toResponse)));
    }

    /**
     * 기준일 날짜로, 첫 월 마감 전까지만 넣는다(INV-58). 시리얼 제품은 수량만큼 장비를 만든다. 타사 소유·대여처·고객사 현장 재고는 대차 기능 전에는 400 {@code
     * OPENING_NOT_ALLOWED}(INV-60).
     */
    @PostMapping("/opening")
    @PreAuthorize("hasAuthority('STOCK_ADJUST')")
    ResponseEntity<ApiResponse<StockTransactionResponse>> opening(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody OpeningRequest request) {
        OpeningCommand command = new OpeningCommand(
                request.businessDate(),
                request.note(),
                request.lines().stream()
                        .map(line -> new OpeningCommand.Line(
                                line.productId(),
                                line.locationId(),
                                line.stockCondition(),
                                ownerOrOwn(line.ownerType()),
                                line.ownerPartnerId(),
                                line.quantity(),
                                line.loanDocumentId(),
                                line.serials() == null
                                        ? List.of()
                                        : line.serials().stream()
                                                .map(s -> new OpeningCommand.Serial(s.serialNo(), s.note()))
                                                .toList()))
                        .toList());
        return created(
                key,
                user,
                "inventory.opening",
                request,
                () -> openingService.open(command, key.toString(), canCorrectRecords(user), user.id()));
    }

    /** 자사 창고 위치끼리만 옮긴다. 상태·소유는 바꾸지 않는다. 시리얼 제품은 옮길 장비를 고른다. */
    @PostMapping("/transfer")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    ResponseEntity<ApiResponse<StockTransactionResponse>> transfer(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody TransferRequest request) {
        TransferCommand command = new TransferCommand(
                request.businessDate(),
                request.note(),
                request.lines().stream()
                        .map(line -> new TransferCommand.Line(
                                line.productId(),
                                line.fromLocationId(),
                                line.toLocationId(),
                                line.stockCondition(),
                                ownerOrOwn(line.ownerType()),
                                line.ownerPartnerId(),
                                line.quantity(),
                                line.equipmentIds()))
                        .toList());
        return created(
                key,
                user,
                "inventory.transfer",
                request,
                () -> transferService.transfer(command, key.toString(), canCorrectRecords(user), user.id()));
    }

    /**
     * 같은 위치 안에서 상태만 바꾼다: 검수 대기 → 정상·불량, 정상 → 불량(사유 필수). 그 밖은 400 {@code INSPECTION_NOT_ALLOWED}(5.2, #68). 시리얼
     * 제품은 판정할 장비를 고른다.
     */
    @PostMapping("/inspection-result")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    ResponseEntity<ApiResponse<StockTransactionResponse>> inspectionResult(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody InspectionRequest request) {
        InspectionCommand command = new InspectionCommand(
                request.businessDate(),
                request.note(),
                request.lines().stream()
                        .map(line -> new InspectionCommand.Line(
                                line.productId(),
                                line.locationId(),
                                ownerOrOwn(line.ownerType()),
                                line.ownerPartnerId(),
                                line.fromCondition(),
                                line.toCondition(),
                                line.quantity(),
                                line.equipmentIds(),
                                line.reason()))
                        .toList());
        return created(
                key,
                user,
                "inventory.inspection-result",
                request,
                () -> inspectionService.judge(command, key.toString(), canCorrectRecords(user), user.id()));
    }

    /** 중복 요청 키로 감싸 처리하고, 만든 처리 묶음을 줄과 함께 다시 읽어 201로 돌려준다. 같은 키로 다시 오면 처음 응답을 그대로 돌려준다. */
    @SuppressWarnings("unchecked")
    private ResponseEntity<ApiResponse<StockTransactionResponse>> created(
            UUID key, LoginUser user, String action, Object request, Supplier<UUID> work) {
        return (ResponseEntity<ApiResponse<StockTransactionResponse>>) idempotency.execute(
                key,
                user.id(),
                action,
                request,
                () -> ResponseEntity.status(HttpStatus.CREATED)
                        .body(ApiResponse.created(mapper.toResponse(queryService.transaction(work.get())))));
    }

    private static boolean canCorrectRecords(LoginUser user) {
        return user.permissions().contains(RECORD_CORRECT);
    }

    private static OwnerType ownerOrOwn(OwnerType ownerType) {
        return ownerType == null ? OwnerType.OWN : ownerType;
    }
}
