package kr.co.unipoint.asset.delivery.web;

import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.common.api.IdempotencyExecutor;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.delivery.application.DeliveryFilter;
import kr.co.unipoint.asset.delivery.application.DeliveryQueries;
import kr.co.unipoint.asset.delivery.application.DirectDeliveryCommand;
import kr.co.unipoint.asset.delivery.application.DirectDeliveryService;
import kr.co.unipoint.asset.delivery.domain.DeliveryRoute;
import kr.co.unipoint.asset.delivery.domain.DeliveryStatus;
import kr.co.unipoint.asset.delivery.web.request.DeliveryCancelRequest;
import kr.co.unipoint.asset.delivery.web.request.DirectDeliveryRequest;
import kr.co.unipoint.asset.delivery.web.response.DeliveryPageResponse;
import kr.co.unipoint.asset.delivery.web.response.DeliveryResponse;
import kr.co.unipoint.asset.delivery.web.response.DeliveryResponseMapper;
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
 * 납품 현황·회차 상세·현장 직납·직납 회차 취소 (API 목록 "납품 현황", "납품 회차 상세", "현장 직납 기록", "직납 회차 취소"). 조회는 모두, 직납과 그 취소는
 * {@code STOCK_OPERATE}이고 {@code Idempotency-Key}가 필수다. {@code RECORD_CORRECT}가 있으면 7일보다 지난 날짜도 된다.
 */
@RestController
@RequestMapping("/api/v1/delivery")
class DeliveryController {

    private static final String RECORD_CORRECT = "RECORD_CORRECT";

    private final DeliveryQueries deliveries;
    private final DirectDeliveryService directService;
    private final DeliveryResponseMapper mapper;
    private final IdempotencyExecutor idempotency;

    DeliveryController(
            DeliveryQueries deliveries,
            DirectDeliveryService directService,
            DeliveryResponseMapper mapper,
            IdempotencyExecutor idempotency) {
        this.deliveries = deliveries;
        this.directService = directService;
        this.mapper = mapper;
        this.idempotency = idempotency;
    }

    /**
     * 납품 회차 목록(품목 포함). 상태를 주지 않으면 확정만. {@code salesDocumentId}를 주면 그 문서의 품목별 매출 수량·누적 납품(반품 차감)·마감·남은
     * 수량({@code summary})을 더한다(F3). {@code transactionId}는 그 창고 출고 처리 묶음의 회차를 찾는다(출고 정정). {@code productId}는 그 제품 품목이 있는 회차,
     * {@code purchaseDocumentId}는 그 매입·선발주 문서 품목으로 직납한 회차. 정렬 {@code deliveryDate}(기본
     * 내림차순)·{@code deliveryNo}.
     */
    @GetMapping
    ApiResponse<DeliveryPageResponse> list(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) UUID salesDocumentId,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) DeliveryRoute route,
            @RequestParam(required = false) List<DeliveryStatus> status,
            @RequestParam(required = false) LocalDate deliveryDateFrom,
            @RequestParam(required = false) LocalDate deliveryDateTo,
            @RequestParam(required = false) UUID transactionId,
            @RequestParam(required = false) UUID productId,
            @RequestParam(required = false) UUID purchaseDocumentId,
            @ParameterObject @SortDefault(sort = "deliveryDate", direction = Sort.Direction.DESC) Pageable pageable) {
        DeliveryFilter filter = new DeliveryFilter(
                projectId,
                salesDocumentId,
                customerId,
                route,
                status,
                deliveryDateFrom,
                deliveryDateTo,
                transactionId,
                productId,
                purchaseDocumentId);
        return ApiResponse.ok(DeliveryPageResponse.of(
                PageResponse.from(deliveries.findPage(filter, pageable).map(mapper::toResponse)),
                salesDocumentId == null ? null : deliveries.summary(salesDocumentId)));
    }

    /** 품목과 반품 기록({@code returns})을 넣는다. 없으면 404. */
    @GetMapping("/{id}")
    ApiResponse<DeliveryResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(
                mapper.toResponse(deliveries.find(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND))));
    }

    /**
     * 공급사가 고객사 현장으로 바로 보낸 물건을 기록한다. 창고 재고·처리 이력은 그대로이고(INV-34), 납품 회차(직납, 확정)를 만들고 매출·발주 품목의 처리 수량을
     * 올린다. 시리얼 제품은 장비가 납품 완료(납품처 = 매출 문서 거래처)로 생긴다. 매출·발주 잔량을 넘으면 400 {@code DELIVERY_EXCEEDS_REMAINING}({@code
     * details}에 문서·잔량), 창고 경유 품목·다른 제품이면 400 {@code TRADE_LINE_MISMATCH}. 차입 직납은 발주 품목 대신 대차 품목({@code
     * loanLineId})을 준다: 장비는 빌려준 업체 소유, 대차 품목의 받은 수량이 오르고, ③ 원물 반환 방식이면 400 {@code LOAN_NO_PERMANENT_DELIVERY}(INV-40).
     * 201.
     */
    @PostMapping("/direct")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    @SuppressWarnings("unchecked")
    ResponseEntity<ApiResponse<DeliveryResponse>> direct(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody DirectDeliveryRequest request) {
        DirectDeliveryCommand command = new DirectDeliveryCommand(
                request.salesDocumentId(),
                request.deliveryDate(),
                request.place(),
                request.note(),
                request.lines().stream()
                        .map(l -> new DirectDeliveryCommand.Line(
                                l.salesLineId(),
                                l.purchaseLineId(),
                                l.loanLineId(),
                                l.quantity(),
                                l.serials() == null
                                        ? List.of()
                                        : l.serials().stream()
                                                .map(DirectDeliveryRequest.DirectSerial::serialNo)
                                                .toList()))
                        .toList());
        boolean canCorrectRecords = user.permissions().contains(RECORD_CORRECT);
        return (ResponseEntity<ApiResponse<DeliveryResponse>>) idempotency.execute(
                key, user.id(), "delivery.direct", request, () -> {
                    UUID id = directService.deliver(command, canCorrectRecords, user.id());
                    return ResponseEntity.status(HttpStatus.CREATED)
                            .body(ApiResponse.created(
                                    mapper.toResponse(deliveries.find(id).orElseThrow())));
                });
    }

    /**
     * 직납 회차를 취소한다(취소 사유 필수). 회차는 취소로 남고, 매출·발주 품목의 처리 수량이 되돌아가고, 장비는 입고 취소(받은 적 없음)가 된다. 원래 납품일로 날짜
     * 규칙을 본다. 창고 출고 회차·이미 취소·반품 있음·상태가 바뀐 장비면 400 {@code REVERSAL_NOT_ALLOWED}({@code details.reason} {@code
     * NOT_DIRECT}·{@code ALREADY_REVERSED}·{@code RETURNED}·{@code EQUIPMENT_CHANGED}). 없으면 404. 200.
     */
    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    @SuppressWarnings("unchecked")
    ResponseEntity<ApiResponse<DeliveryResponse>> cancel(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @PathVariable UUID id,
            @Valid @RequestBody DeliveryCancelRequest request) {
        boolean canCorrectRecords = user.permissions().contains(RECORD_CORRECT);
        return (ResponseEntity<ApiResponse<DeliveryResponse>>) idempotency.execute(
                key, user.id(), "delivery.cancel", new CancelKey(id, request), () -> {
                    directService.cancel(id, request.version(), request.reason(), canCorrectRecords, user.id());
                    return ResponseEntity.ok(
                            ApiResponse.ok(mapper.toResponse(deliveries.find(id).orElseThrow())));
                });
    }

    /** 같은 중복 요청 키로 다른 회차를 취소하지 않게 회차 id까지 비교한다. */
    private record CancelKey(UUID id, DeliveryCancelRequest request) {}
}
