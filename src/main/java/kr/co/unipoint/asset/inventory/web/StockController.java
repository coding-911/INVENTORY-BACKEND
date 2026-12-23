package kr.co.unipoint.asset.inventory.web;

import jakarta.validation.Valid;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.CsvExport;
import kr.co.unipoint.asset.common.api.IdempotencyExecutor;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.Corrected;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.application.InspectionCommand;
import kr.co.unipoint.asset.inventory.application.InspectionService;
import kr.co.unipoint.asset.inventory.application.OpeningCommand;
import kr.co.unipoint.asset.inventory.application.OpeningService;
import kr.co.unipoint.asset.inventory.application.ReversalService;
import kr.co.unipoint.asset.inventory.application.StockFilter;
import kr.co.unipoint.asset.inventory.application.StockGrouping;
import kr.co.unipoint.asset.inventory.application.StockQueryService;
import kr.co.unipoint.asset.inventory.application.TransferCommand;
import kr.co.unipoint.asset.inventory.application.TransferService;
import kr.co.unipoint.asset.inventory.domain.TransactionType;
import kr.co.unipoint.asset.inventory.web.request.InspectionCorrectionRequest;
import kr.co.unipoint.asset.inventory.web.request.InspectionRequest;
import kr.co.unipoint.asset.inventory.web.request.OpeningCorrectionRequest;
import kr.co.unipoint.asset.inventory.web.request.OpeningRequest;
import kr.co.unipoint.asset.inventory.web.request.TransferCorrectionRequest;
import kr.co.unipoint.asset.inventory.web.request.TransferRequest;
import kr.co.unipoint.asset.inventory.web.response.CorrectionResponse;
import kr.co.unipoint.asset.inventory.web.response.InventoryResponseMapper;
import kr.co.unipoint.asset.inventory.web.response.StockBalanceResponse;
import kr.co.unipoint.asset.inventory.web.response.StockTransactionResponse;
import kr.co.unipoint.asset.inventory.web.response.WarehouseStockResponse;
import kr.co.unipoint.asset.user.api.LoginUser;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.SortDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 재고 목록, 창고별 재고, 초기 재고 넣기, 위치 옮기기, 검수 판정 (API 목록 "재고 목록", "창고별 재고", "초기 재고 넣기", "위치 옮기기", "검수 판정"). 조회는 로그인한 누구나, 초기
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
    private final ReversalService reversalService;
    private final IdempotencyExecutor idempotency;
    private final InventoryResponseMapper mapper;
    private final Clock clock;

    StockController(
            StockQueryService queryService,
            OpeningService openingService,
            TransferService transferService,
            InspectionService inspectionService,
            ReversalService reversalService,
            IdempotencyExecutor idempotency,
            InventoryResponseMapper mapper,
            Clock clock) {
        this.queryService = queryService;
        this.openingService = openingService;
        this.transferService = transferService;
        this.inspectionService = inspectionService;
        this.reversalService = reversalService;
        this.idempotency = idempotency;
        this.mapper = mapper;
        this.clock = clock;
    }

    /**
     * 현재 재고 테이블을 그대로 읽는다(INV-01).
     *
     * @param stockCondition 여러 개 가능
     * @param keyword Item Code·제품명에 들어 있는 글자
     * @param includeZero 수량 0인 줄도 보일지
     * @param internalOnly true면 자사 창고 위치만(창고 재고, 대여처·수리처·고객사 현장 제외). 홈 품목군 카드와 같은 범위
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
            @RequestParam(defaultValue = "false") boolean internalOnly,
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
                includeZero,
                internalOnly);
        return ApiResponse.ok(
                PageResponse.from(queryService.stock(filter, groupBy, pageable).map(mapper::toResponse)));
    }

    /**
     * 창고별 재고: 지우지 않은 창고마다 그 창고 위치들의 상태별 수량과 합계. 재고가 없는 창고도 0으로 준다.
     *
     * @param keyword 창고 코드·이름에 들어 있는 글자
     * @param pageable 정렬할 수 있는 항목: warehouseCode, warehouseName, quantity. 기본 warehouseCode 오름차순
     */
    @GetMapping("/stock/warehouse")
    ApiResponse<PageResponse<WarehouseStockResponse>> stockByWarehouse(
            @RequestParam(required = false) String keyword,
            @ParameterObject @SortDefault("warehouseCode") Pageable pageable) {
        return ApiResponse.ok(PageResponse.from(
                queryService.stockByWarehouse(keyword, pageable).map(mapper::toResponse)));
    }

    /**
     * 재고 목록 내보내기(CSV, TB11). 조건·정렬은 재고 목록과 같고 열은 화면과 같다: 제품별은 Item Code·제품명·단위·배정·배정 가능·상태별 수량·합계, 위치별은
     * 위치·위치 이름·창고·상태별 수량·합계, 묶지 않으면 제품·위치·상태·소유·수량. 50,000줄이 넘으면 400 {@code EXPORT_TOO_LARGE}.
     */
    @GetMapping("/stock/export")
    ResponseEntity<byte[]> stockExport(
            @RequestParam(required = false) UUID productId,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) UUID warehouseId,
            @RequestParam(required = false) UUID locationId,
            @RequestParam(required = false) List<StockCondition> stockCondition,
            @RequestParam(required = false) OwnerType ownerType,
            @RequestParam(required = false) UUID ownerPartnerId,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "false") boolean includeZero,
            @RequestParam(defaultValue = "false") boolean internalOnly,
            @RequestParam(defaultValue = "NONE") StockGrouping groupBy,
            @ParameterObject Sort sort) {
        StockFilter filter = new StockFilter(
                productId,
                categoryId,
                warehouseId,
                locationId,
                stockCondition,
                ownerType,
                ownerPartnerId,
                keyword,
                includeZero,
                internalOnly);
        List<List<Object>> rows = CsvExport.fetchAll(p -> queryService.stock(filter, groupBy, p), sort).stream()
                .map(row -> InventoryCsv.stockRow(groupBy, row))
                .toList();
        return CsvExport.response(
                InventoryCsv.fileName(groupBy), LocalDate.now(clock), InventoryCsv.stockHeader(groupBy), rows);
    }

    /**
     * 기준일 날짜로, 첫 월 마감 전까지만 넣는다(INV-58). 시리얼 제품은 수량만큼 장비를 만든다. 타사 소유·대여처·고객사 현장 재고는 기준일 전 대차의 품목
     * ({@code loanLineId})에 연결해야 하고(없으면 400 {@code OPENING_NOT_ALLOWED}, INV-60), 대차 문서 하나씩 따로 넣는다(#86). 그 대차 품목의
     * 받은·내보낸 수량이 오른다. 검사 순서·오류는 {@link OpeningService#open}.
     */
    @PostMapping("/opening")
    @PreAuthorize("hasAuthority('STOCK_ADJUST')")
    ResponseEntity<ApiResponse<StockTransactionResponse>> opening(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody OpeningRequest request) {
        OpeningCommand command = openingCommand(request);
        return created(
                key,
                user,
                "inventory.opening",
                request,
                () -> openingService.open(command, key.toString(), canCorrectRecords(user), user.id()));
    }

    /**
     * 초기 재고 정정: 원래 초기 재고의 남은 줄을 모두 취소하고 같은 트랜잭션에서 본문으로 다시 기록한다. 원래 묶음이 없거나 유형이 다르면 404. 취소 검사·오류는 처리
     * 취소({@link ReversalService#reverse}), 다시 기록은 초기 재고와 같다. 201.
     */
    @PostMapping("/opening/{transactionId}/correction")
    @PreAuthorize("hasAuthority('STOCK_ADJUST')")
    ResponseEntity<ApiResponse<CorrectionResponse>> correctOpening(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @PathVariable UUID transactionId,
            @Valid @RequestBody OpeningCorrectionRequest request) {
        OpeningCommand command = openingCommand(request.opening());
        return corrected(
                key,
                user,
                "inventory.opening.correction",
                new CorrectionKey(transactionId, request),
                () -> reversalService.correct(
                        transactionId,
                        TransactionType.OPENING,
                        request.reason(),
                        key.toString(),
                        canCorrectRecords(user),
                        true,
                        user.id(),
                        c -> openingService.open(command, key.toString(), canCorrectRecords(user), user.id())));
    }

    private static OpeningCommand openingCommand(OpeningRequest request) {
        return new OpeningCommand(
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
                                line.loanLineId(),
                                line.serials() == null
                                        ? List.of()
                                        : line.serials().stream()
                                                .map(s -> new OpeningCommand.Serial(s.serialNo(), s.note()))
                                                .toList()))
                        .toList());
    }

    /** 자사 창고 위치끼리만 옮긴다. 상태·소유는 바꾸지 않는다. 시리얼 제품은 옮길 장비를 고른다. */
    @PostMapping("/transfer")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    ResponseEntity<ApiResponse<StockTransactionResponse>> transfer(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody TransferRequest request) {
        TransferCommand command = transferCommand(request);
        return created(
                key,
                user,
                "inventory.transfer",
                request,
                () -> transferService.transfer(command, key.toString(), canCorrectRecords(user), user.id()));
    }

    /**
     * 위치 옮기기 정정: 원래 옮기기의 남은 줄을 모두 취소하고 같은 트랜잭션에서 본문으로 다시 기록한다. 원래 묶음이 없거나 유형이 다르면 404. 취소 검사·오류는 처리
     * 취소({@link ReversalService#reverse}), 다시 기록은 위치 옮기기와 같다. 201.
     */
    @PostMapping("/transfer/{transactionId}/correction")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    ResponseEntity<ApiResponse<CorrectionResponse>> correctTransfer(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @PathVariable UUID transactionId,
            @Valid @RequestBody TransferCorrectionRequest request) {
        TransferCommand command = transferCommand(request.transfer());
        return corrected(
                key,
                user,
                "inventory.transfer.correction",
                new CorrectionKey(transactionId, request),
                () -> reversalService.correct(
                        transactionId,
                        TransactionType.TRANSFER,
                        request.reason(),
                        key.toString(),
                        canCorrectRecords(user),
                        false,
                        user.id(),
                        c -> transferService.transfer(command, key.toString(), canCorrectRecords(user), user.id())));
    }

    private static TransferCommand transferCommand(TransferRequest request) {
        return new TransferCommand(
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
        InspectionCommand command = inspectionCommand(request);
        return created(
                key,
                user,
                "inventory.inspection-result",
                request,
                () -> inspectionService.judge(command, key.toString(), canCorrectRecords(user), user.id()));
    }

    /**
     * 검수 판정 정정: 원래 판정의 남은 줄을 모두 취소하고 같은 트랜잭션에서 본문으로 다시 기록한다. 원래 묶음이 없거나 유형이 다르면 404. 취소 검사·오류는 처리
     * 취소({@link ReversalService#reverse}), 다시 기록은 검수 판정와 같다. 201.
     */
    @PostMapping("/inspection-result/{transactionId}/correction")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    ResponseEntity<ApiResponse<CorrectionResponse>> correctInspection(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @PathVariable UUID transactionId,
            @Valid @RequestBody InspectionCorrectionRequest request) {
        InspectionCommand command = inspectionCommand(request.inspection());
        return corrected(
                key,
                user,
                "inventory.inspection-result.correction",
                new CorrectionKey(transactionId, request),
                () -> reversalService.correct(
                        transactionId,
                        TransactionType.INSPECTION_RESULT,
                        request.reason(),
                        key.toString(),
                        canCorrectRecords(user),
                        false,
                        user.id(),
                        c -> inspectionService.judge(command, key.toString(), canCorrectRecords(user), user.id())));
    }

    private static InspectionCommand inspectionCommand(InspectionRequest request) {
        return new InspectionCommand(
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

    /** 중복 요청 키로 감싸 정정하고, 취소 묶음과 다시 기록한 묶음을 줄과 함께 다시 읽어 201로 돌려준다. */
    @SuppressWarnings("unchecked")
    private ResponseEntity<ApiResponse<CorrectionResponse>> corrected(
            UUID key, LoginUser user, String action, Object request, Supplier<Corrected> work) {
        return (ResponseEntity<ApiResponse<CorrectionResponse>>) idempotency.execute(
                key, user.id(), action, request, () -> {
                    Corrected ids = work.get();
                    return ResponseEntity.status(HttpStatus.CREATED)
                            .body(ApiResponse.created(new CorrectionResponse(
                                    mapper.toResponse(queryService.transaction(ids.reversalId())),
                                    mapper.toResponse(queryService.transaction(ids.correctionId())))));
                });
    }

    /** 같은 중복 요청 키로 다른 묶음을 정정하지 않게 묶음 id까지 비교한다. */
    private record CorrectionKey(UUID transactionId, Object request) {}

    private static boolean canCorrectRecords(LoginUser user) {
        return user.permissions().contains(RECORD_CORRECT);
    }

    private static OwnerType ownerOrOwn(OwnerType ownerType) {
        return ownerType == null ? OwnerType.OWN : ownerType;
    }
}
