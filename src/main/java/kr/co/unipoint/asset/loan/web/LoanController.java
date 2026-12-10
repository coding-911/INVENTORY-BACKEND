package kr.co.unipoint.asset.loan.web;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.IdempotencyExecutor;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.inventory.web.response.StockTransactionResponse;
import kr.co.unipoint.asset.inventory.web.response.StockTransactionResponses;
import kr.co.unipoint.asset.loan.application.LoanFilter;
import kr.co.unipoint.asset.loan.application.LoanLineInput;
import kr.co.unipoint.asset.loan.application.LoanMovementService;
import kr.co.unipoint.asset.loan.application.LoanService;
import kr.co.unipoint.asset.loan.domain.LoanDirection;
import kr.co.unipoint.asset.loan.domain.LoanLineFields;
import kr.co.unipoint.asset.loan.domain.LoanStatus;
import kr.co.unipoint.asset.loan.domain.SettlementMethod;
import kr.co.unipoint.asset.loan.web.request.LoanApprovalRequest;
import kr.co.unipoint.asset.loan.web.request.LoanCreateRequest;
import kr.co.unipoint.asset.loan.web.request.LoanDueDateRequest;
import kr.co.unipoint.asset.loan.web.request.LoanIssueRequest;
import kr.co.unipoint.asset.loan.web.request.LoanLineRequest;
import kr.co.unipoint.asset.loan.web.request.LoanReceiveRequest;
import kr.co.unipoint.asset.loan.web.request.LoanUpdateRequest;
import kr.co.unipoint.asset.loan.web.request.TempInstallRequest;
import kr.co.unipoint.asset.loan.web.request.VersionRequest;
import kr.co.unipoint.asset.loan.web.response.LoanDocumentResponse;
import kr.co.unipoint.asset.loan.web.response.LoanResponseMapper;
import kr.co.unipoint.asset.user.api.LoginUser;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.SortDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 대차 문서 목록·상세·만들기·수정·삭제·복구·기한 바꾸기·대여 승인 요청 (API 목록 "대차 문서 …")과 대차 이동(차입 받기·대여 출고·임시 설치). 조회는 로그인한
 * 누구나, 나머지는 {@code STOCK_OPERATE}(권한 매트릭스 2절). 기준일 전 대차는 {@code STOCK_ADJUST}도 있어야 만든다. 문서 변경은 version으로 같은 요청을
 * 막아 {@code Idempotency-Key}를 받지 않고, 재고를 움직이는 이동은 받는다(필수).
 */
@RestController
@RequestMapping("/api/v1/loan")
class LoanController {

    private static final String STOCK_ADJUST = "STOCK_ADJUST";
    private static final String RECORD_CORRECT = "RECORD_CORRECT";

    private final LoanService loanService;
    private final LoanMovementService movementService;
    private final LoanResponseMapper mapper;
    private final StockTransactionResponses transactions;
    private final IdempotencyExecutor idempotency;

    LoanController(
            LoanService loanService,
            LoanMovementService movementService,
            LoanResponseMapper mapper,
            StockTransactionResponses transactions,
            IdempotencyExecutor idempotency) {
        this.loanService = loanService;
        this.movementService = movementService;
        this.mapper = mapper;
        this.transactions = transactions;
        this.idempotency = idempotency;
    }

    /**
     * 품목은 넣고 변경 이력은 넣지 않는다.
     *
     * @param status 상태, 여러 개 가능
     * @param overdue true면 기한이 지난 진행 중 문서만
     * @param productId 이 제품의 품목이 있는 문서
     * @param loanNo 대차 번호에 들어 있는 글자
     * @param deleted true면 삭제된 문서만(복구 화면), 아니면 삭제되지 않은 문서만
     * @param pageable 정렬할 수 있는 항목: createdAt, dueDate, loanNo, deletedAt. 기본 createdAt 내림차순
     */
    @GetMapping
    ApiResponse<PageResponse<LoanDocumentResponse>> list(
            @RequestParam(required = false) LoanDirection direction,
            @RequestParam(required = false) UUID partnerId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) List<LoanStatus> status,
            @RequestParam(required = false) SettlementMethod settlementMethod,
            @RequestParam(defaultValue = "false") boolean overdue,
            @RequestParam(required = false) UUID productId,
            @RequestParam(required = false) String loanNo,
            @RequestParam(defaultValue = "false") boolean deleted,
            @ParameterObject @SortDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        LoanFilter filter = new LoanFilter(
                direction, partnerId, projectId, status, settlementMethod, overdue, productId, loanNo, deleted);
        return ApiResponse.ok(
                PageResponse.from(loanService.list(filter, pageable).map(mapper::toResponse)));
    }

    /**
     * 진행 중으로 만든다. 재고는 바뀌지 않는다. 대여(기준일 전 대차 제외)는 승인 요청({@code LOAN_OUT})이 함께 생기고({@code reviewRequestId}), 승인되기
     * 전에는 대여 출고를 할 수 없다(INV-41). 기준일 전 대차를 {@code STOCK_ADJUST} 없이 만들면 403, 거래처·제품이 없거나 사용 중지면 400, 프로젝트가 진행
     * 중이 아니면 400.
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    ApiResponse<LoanDocumentResponse> create(
            @AuthenticationPrincipal LoginUser user, @Valid @RequestBody LoanCreateRequest request) {
        LoanService.LoanCreate create = new LoanService.LoanCreate(
                request.direction(),
                request.partnerId(),
                request.projectId(),
                request.settlementMethod(),
                request.dueDate(),
                Boolean.TRUE.equals(request.preCutover()),
                request.note(),
                request.lines().stream().map(LoanController::fields).toList(),
                request.reviewerId());
        boolean canAdjustStock = user.permissions().contains(STOCK_ADJUST);
        return ApiResponse.created(mapper.toResponse(loanService.create(create, canAdjustStock, user.id())));
    }

    /** 품목·변경 이력을 넣는다. 삭제된 문서도 준다({@code deletedAt}·{@code deletedBy}). */
    @GetMapping("/{id}")
    ApiResponse<LoanDocumentResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(mapper.toResponse(loanService.get(id)));
    }

    /**
     * 진행 중인 문서만 고친다(아니면 400 {@code LOAN_STATE_INVALID}). 받거나 내보낸 문서는 상대 업체를 바꿀 수 없고({@code LOAN_STATE_INVALID}),
     * 받거나 내보내거나 정산한 품목은 제품을 바꾸거나 뺄 수 없으며 그 수량 아래로 줄일 수 없다(400). 승인이 필요한 대여의 상대 업체·품목이 바뀌면 승인을 다시 받는다
     * ({@code reviewerId} 필수).
     */
    @PatchMapping("/{id}")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    ApiResponse<LoanDocumentResponse> update(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody LoanUpdateRequest request) {
        List<LoanLineInput> lines = request.lines().stream()
                .map(line -> new LoanLineInput(line.id(), fields(line)))
                .toList();
        LoanService.LoanUpdate update = new LoanService.LoanUpdate(
                request.version(),
                request.partnerId(),
                request.projectId(),
                request.note(),
                lines,
                request.reviewerId());
        return ApiResponse.ok(mapper.toResponse(loanService.update(id, update, user.id())));
    }

    /** 받거나 내보내거나 정산한 것이 없는 문서만 지운다. 아니면 400 {@code LOAN_HAS_HISTORY}. 대기 중인 대여 승인 요청은 닫힌다. */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    ApiResponse<Void> delete(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody VersionRequest request) {
        loanService.delete(id, request.version(), user.id());
        return ApiResponse.ok(null);
    }

    /** 삭제된 문서를 되살린다(INV-54). 삭제되지 않은 문서면 404. 닫힌 대여 승인은 다시 요청한다. */
    @PostMapping("/{id}/restore")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    ApiResponse<LoanDocumentResponse> restore(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody VersionRequest request) {
        return ApiResponse.ok(mapper.toResponse(loanService.restore(id, request.version(), user.id())));
    }

    /**
     * 기한을 바로 바꾸고 사유를 변경 이력에 남기며 사후 확인 요청({@code LOAN_DUE_CHANGE})을 만든다(#72, INV-77). 진행 중이 아니면 400 {@code
     * LOAN_STATE_INVALID}, 지금 기한과 같으면 400.
     */
    @PostMapping("/{id}/due-date")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    ApiResponse<LoanDocumentResponse> changeDueDate(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody LoanDueDateRequest request) {
        return ApiResponse.ok(mapper.toResponse(loanService.changeDueDate(
                id, request.version(), request.dueDate(), request.reason(), request.reviewerId(), user.id())));
    }

    /** 반려됐거나(REJECTED) 삭제로 닫힌(REQUIRED) 대여 승인을 다시 요청한다(INV-41). 아니면 400 {@code LOAN_STATE_INVALID}. */
    @PostMapping("/{id}/approval-request")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    ApiResponse<LoanDocumentResponse> requestApproval(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody LoanApprovalRequest request) {
        return ApiResponse.ok(
                mapper.toResponse(loanService.requestApproval(id, request.version(), request.reviewerId(), user.id())));
    }

    /**
     * 차입(IN) 문서의 품목을 받는다(LOAN_IN_RECEIPT, 소유는 빌려준 업체). 자사 창고로 받거나, 원물 반환(③) 방식이면 고객사 현장으로 바로 받는다(직접 임시
     * 설치, 장비 TEMP_INSTALLED, 프로젝트 필수). ①② 방식을 고객사 현장으로 받으면 400 {@code LOAN_NO_PERMANENT_DELIVERY}(차입 직납을 쓴다). 차입·진행
     * 중이 아니면 {@code LOAN_STATE_INVALID}, 남은 수량을 넘으면 {@code LOAN_EXCEEDS_REMAINING}. 201, 처리 묶음.
     */
    @PostMapping("/{id}/receive")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    ResponseEntity<ApiResponse<StockTransactionResponse>> receive(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @PathVariable UUID id,
            @Valid @RequestBody LoanReceiveRequest request) {
        LoanMovementService.Receive command = new LoanMovementService.Receive(
                request.businessDate(),
                request.locationId(),
                request.projectId(),
                request.note(),
                request.lines().stream()
                        .map(line -> new LoanMovementService.ReceiveLine(
                                line.loanLineId(),
                                line.stockCondition(),
                                line.quantity(),
                                line.serials() == null
                                        ? List.of()
                                        : line.serials().stream()
                                                .map(LoanReceiveRequest.LoanReceiveSerial::serialNo)
                                                .toList()))
                        .toList());
        return created(
                key,
                user,
                "loan.receive",
                new Keyed(id, request),
                () -> movementService.receive(id, command, key.toString(), canCorrectRecords(user), user.id()));
    }

    /**
     * 승인된 대여(OUT) 문서의 품목을 자사 창고의 자사 소유 정상 재고에서 빌려 가는 업체의 대여처 위치로 내보낸다(LOAN_OUT_ISSUE, 장비 LOANED_OUT). 대여·진행
     * 중이 아니거나 승인 전이면 {@code LOAN_STATE_INVALID}(INV-41), 남은 수량을 넘으면 {@code LOAN_EXCEEDS_REMAINING}, 배정분이면 {@code
     * ALLOCATION_SHORTAGE}. 201, 처리 묶음.
     */
    @PostMapping("/{id}/issue")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    ResponseEntity<ApiResponse<StockTransactionResponse>> issue(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @PathVariable UUID id,
            @Valid @RequestBody LoanIssueRequest request) {
        LoanMovementService.Issue command = new LoanMovementService.Issue(
                request.businessDate(),
                request.toLocationId(),
                request.note(),
                request.lines().stream()
                        .map(line -> new LoanMovementService.IssueLine(
                                line.loanLineId(),
                                line.fromLocationId(),
                                line.quantity(),
                                line.equipmentIds() == null ? List.of() : line.equipmentIds()))
                        .toList());
        return created(
                key,
                user,
                "loan.issue",
                new Keyed(id, request),
                () -> movementService.issue(id, command, key.toString(), canCorrectRecords(user), user.id()));
    }

    /**
     * 원물 반환(③) 방식으로 빌려 자사 창고에 받은 재고를 고객사 현장에 임시 설치한다(TEMP_INSTALL, 소유는 그대로, 장비 TEMP_INSTALLED, INV-40). 차입 잔량과
     * 매출 납품 잔량은 바뀌지 않는다. ③ 차입이 아니면 {@code LOAN_STATE_INVALID}. 201, 처리 묶음.
     */
    @PostMapping("/{id}/temp-install")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    ResponseEntity<ApiResponse<StockTransactionResponse>> tempInstall(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @PathVariable UUID id,
            @Valid @RequestBody TempInstallRequest request) {
        LoanMovementService.TempInstall command = new LoanMovementService.TempInstall(
                request.businessDate(),
                request.projectId(),
                request.siteLocationId(),
                request.note(),
                request.lines().stream()
                        .map(line -> new LoanMovementService.TempInstallItem(
                                line.productId(),
                                line.fromLocationId(),
                                line.quantity(),
                                line.equipmentIds() == null ? List.of() : line.equipmentIds()))
                        .toList());
        return created(
                key,
                user,
                "loan.temp-install",
                new Keyed(id, request),
                () -> movementService.tempInstall(id, command, key.toString(), canCorrectRecords(user), user.id()));
    }

    /** 같은 중복 요청 키로 다른 문서를 처리하지 않게 문서 id까지 비교한다. */
    private record Keyed(UUID loanId, Object request) {}

    @SuppressWarnings("unchecked")
    private ResponseEntity<ApiResponse<StockTransactionResponse>> created(
            UUID key, LoginUser user, String action, Object request, Supplier<UUID> work) {
        return (ResponseEntity<ApiResponse<StockTransactionResponse>>) idempotency.execute(
                key,
                user.id(),
                action,
                request,
                () -> ResponseEntity.status(HttpStatus.CREATED)
                        .body(ApiResponse.created(transactions.find(work.get()))));
    }

    private static boolean canCorrectRecords(LoginUser user) {
        return user.permissions().contains(RECORD_CORRECT);
    }

    private static LoanLineFields fields(LoanLineRequest line) {
        return new LoanLineFields(line.productId(), line.quantity(), line.note());
    }
}
