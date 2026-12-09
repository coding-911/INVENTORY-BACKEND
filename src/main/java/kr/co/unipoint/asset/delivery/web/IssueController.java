package kr.co.unipoint.asset.delivery.web;

import jakarta.validation.Valid;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.IdempotencyExecutor;
import kr.co.unipoint.asset.delivery.application.DeliveryQueries;
import kr.co.unipoint.asset.delivery.application.DeliveryView;
import kr.co.unipoint.asset.delivery.application.IssueCommand;
import kr.co.unipoint.asset.delivery.application.IssueService;
import kr.co.unipoint.asset.delivery.application.IssueService.CorrectedIssue;
import kr.co.unipoint.asset.delivery.web.request.IssueCorrectionRequest;
import kr.co.unipoint.asset.delivery.web.request.IssueRequest;
import kr.co.unipoint.asset.delivery.web.response.DeliveryResponseMapper;
import kr.co.unipoint.asset.delivery.web.response.IssueCorrectionResponse;
import kr.co.unipoint.asset.delivery.web.response.IssueResponse;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.web.response.StockTransactionResponses;
import kr.co.unipoint.asset.user.api.LoginUser;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 창고 출고와 그 정정 (API 목록 "창고 출고", "창고 출고 정정"). {@code STOCK_OPERATE}. {@code Idempotency-Key}가 필수다. */
@RestController
@RequestMapping("/api/v1/delivery")
class IssueController {

    private static final String RECORD_CORRECT = "RECORD_CORRECT";

    private final IssueService issueService;
    private final DeliveryQueries deliveries;
    private final DeliveryResponseMapper mapper;
    private final StockTransactionResponses transactions;
    private final IdempotencyExecutor idempotency;

    IssueController(
            IssueService issueService,
            DeliveryQueries deliveries,
            DeliveryResponseMapper mapper,
            StockTransactionResponses transactions,
            IdempotencyExecutor idempotency) {
        this.issueService = issueService;
        this.deliveries = deliveries;
        this.mapper = mapper;
        this.transactions = transactions;
        this.idempotency = idempotency;
    }

    /**
     * 확정된 매출 문서의 창고 경유 품목을 자사 창고의 정상 재고에서 내보낸다(부분 출고 가능). 납품 회차(창고 경유, 확정)와 ISSUE 처리 묶음을 함께 만든다. 시리얼
     * 제품은 장비를 고르고, 장비는 납품 완료(납품처 = 문서 거래처)가 된다. 매출 잔량보다 많으면 400 {@code DELIVERY_EXCEEDS_REMAINING}({@code
     * details}에 잔량). 모든 품목의 잔량이 0이 되면 문서가 완료된다.
     *
     * <p>{@code bundle}을 보내면 구성 묶음 납품이다(#90). 품목은 그 묶음의 구성품만, 구성품마다 세트당 수량 × 세트 수까지 낸다(넘으면 400 {@code
     * VALIDATION_FAILED}). 줄여 보낸 회차는 {@code componentShortage}가 true다.
     */
    @PostMapping("/issue")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    @SuppressWarnings("unchecked")
    ResponseEntity<ApiResponse<IssueResponse>> issue(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody IssueRequest request) {
        IssueCommand command = command(request);
        boolean canCorrectRecords = user.permissions().contains(RECORD_CORRECT);
        return (ResponseEntity<ApiResponse<IssueResponse>>) idempotency.execute(
                key, user.id(), "delivery.issue", request, () -> {
                    UUID deliveryId = issueService.issue(command, key.toString(), canCorrectRecords, user.id());
                    DeliveryView delivery = deliveries.find(deliveryId).orElseThrow();
                    return ResponseEntity.status(HttpStatus.CREATED)
                            .body(ApiResponse.created(new IssueResponse(
                                    mapper.toResponse(delivery), transactions.find(delivery.transactionId()))));
                });
    }

    /**
     * 창고 출고 정정: 원래 출고를 묶음 전체 취소하고(원래 납품 회차 취소) 같은 트랜잭션에서 본문으로 다시 출고한다(새 납품 회차). 같은 문서면 잔량 마감된 품목·완료된
     * 문서에도 취소로 되돌린 수량까지 다시 낸다. 원래 회차와 같은 구성 묶음이면 원래 회차에 남긴 구성으로 검사한다(그 뒤 묶음 구성이 바뀌었거나 사용 중지돼도 된다). 원래 묶음이 없거나 창고 출고가 아니면 404. 취소 검사·오류는 처리 취소, 다시 출고는 창고 출고와 같다. 201.
     */
    @PostMapping("/issue/{transactionId}/correction")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    @SuppressWarnings("unchecked")
    ResponseEntity<ApiResponse<IssueCorrectionResponse>> correct(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @PathVariable UUID transactionId,
            @Valid @RequestBody IssueCorrectionRequest request) {
        IssueCommand command = command(request.issue());
        boolean canCorrectRecords = user.permissions().contains(RECORD_CORRECT);
        return (ResponseEntity<ApiResponse<IssueCorrectionResponse>>) idempotency.execute(
                key, user.id(), "delivery.issue.correction", new CorrectionKey(transactionId, request), () -> {
                    CorrectedIssue ids = issueService.correct(
                            transactionId, request.reason(), command, key.toString(), canCorrectRecords, user.id());
                    DeliveryView delivery = deliveries.find(ids.deliveryId()).orElseThrow();
                    return ResponseEntity.status(HttpStatus.CREATED)
                            .body(ApiResponse.created(new IssueCorrectionResponse(
                                    transactions.find(ids.reversalId()),
                                    mapper.toResponse(delivery),
                                    transactions.find(delivery.transactionId()))));
                });
    }

    /** 같은 중복 요청 키로 다른 묶음을 정정하지 않게 묶음 id까지 비교한다. */
    private record CorrectionKey(UUID transactionId, IssueCorrectionRequest request) {}

    private static IssueCommand command(IssueRequest request) {
        return new IssueCommand(
                request.businessDate(),
                request.tradeDocumentId(),
                request.place(),
                request.referenceNo(),
                request.note(),
                request.bundle() == null
                        ? null
                        : new IssueCommand.Bundle(
                                request.bundle().bundleId(), request.bundle().setQuantity()),
                request.lines().stream()
                        .map(line -> new IssueCommand.Line(
                                line.tradeLineId(),
                                line.locationId(),
                                line.ownerType() == null ? OwnerType.OWN : line.ownerType(),
                                line.ownerPartnerId(),
                                line.quantity(),
                                line.equipmentIds()))
                        .toList());
    }
}
