package kr.co.unipoint.asset.delivery.web;

import jakarta.validation.Valid;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.IdempotencyExecutor;
import kr.co.unipoint.asset.delivery.application.ReturnService;
import kr.co.unipoint.asset.delivery.application.ReturnService.CustomerReturnCommand;
import kr.co.unipoint.asset.delivery.application.ReturnService.ExchangeCommand;
import kr.co.unipoint.asset.delivery.application.ReturnService.SupplierReturnCommand;
import kr.co.unipoint.asset.delivery.web.request.CustomerReturnRequest;
import kr.co.unipoint.asset.delivery.web.request.ExchangeRequest;
import kr.co.unipoint.asset.delivery.web.request.SupplierReturnRequest;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.web.response.StockTransactionResponse;
import kr.co.unipoint.asset.inventory.web.response.StockTransactionResponses;
import kr.co.unipoint.asset.user.api.LoginUser;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 고객 반품 받기·교체해 주기·공급사에 반품 (API 목록, 재고 원장 처리 규칙 5.1·5.3·5.5). {@code STOCK_OPERATE}. {@code Idempotency-Key}가 필수다. 모두
 * 만든 처리 묶음을 201로 돌려준다. 취소는 처리 취소(묶음 전체)로 한다.
 */
@RestController
@RequestMapping("/api/v1/delivery")
class ReturnController {

    private static final String RECORD_CORRECT = "RECORD_CORRECT";

    private final ReturnService returnService;
    private final StockTransactionResponses transactions;
    private final IdempotencyExecutor idempotency;

    ReturnController(
            ReturnService returnService, StockTransactionResponses transactions, IdempotencyExecutor idempotency) {
        this.returnService = returnService;
        this.transactions = transactions;
        this.idempotency = idempotency;
    }

    /**
     * 고객이 돌려준 물건을 자사 창고에 검수 대기로 받는다(CUSTOMER_RETURN). 시리얼 장비는 장비만, 수량 제품은 납품 품목과 수량을 고른다. 한 번에 한 프로젝트·납품처의
     * 것만 받는다. 납품 품목의 반품 수량이 늘고 매출 품목의 처리 수량이 준다. 납품 수량보다 많으면 400 {@code RETURN_EXCEEDS_DELIVERED}. 장비는 검수 대기가
     * 되고 납품처·프로젝트가 비워진다.
     */
    @PostMapping("/customer-return")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    ResponseEntity<ApiResponse<StockTransactionResponse>> customerReturn(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody CustomerReturnRequest request) {
        CustomerReturnCommand command = command(request);
        boolean canCorrectRecords = user.permissions().contains(RECORD_CORRECT);
        return created(
                key,
                user,
                "delivery.customer-return",
                request,
                () -> returnService.customerReturn(command, key.toString(), canCorrectRecords, user.id()));
    }

    /**
     * 납품한 장비를 같은 제품의 다른 장비로 바꿔 준다(EXCHANGE, INV-07). 회수 장비는 검수 대기로 들어오고 대체 장비는 같은 프로젝트·납품처로 납품 완료가 된다(한
     * 처리, 건마다 짝 줄). 대체 장비의 보증은 회수 장비에서 승계하거나 {@code warranty}로 정한다(보증 변경 이력). 배정된 대체 장비는 같은 프로젝트 배정이라도 막는다({@code
     * ALLOCATION_SHORTAGE}). 매출 문서는 바뀌지 않는다.
     */
    @PostMapping("/exchange")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    ResponseEntity<ApiResponse<StockTransactionResponse>> exchange(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody ExchangeRequest request) {
        ExchangeCommand command = new ExchangeCommand(
                request.businessDate(),
                request.reason(),
                request.note(),
                request.items().stream()
                        .map(item -> new ExchangeCommand.Item(
                                item.returnedEquipmentId(),
                                item.receiveLocationId(),
                                item.replacementEquipmentId(),
                                item.warranty() == null ? null : item.warranty().startDate(),
                                item.warranty() == null ? null : item.warranty().endDate()))
                        .toList());
        boolean canCorrectRecords = user.permissions().contains(RECORD_CORRECT);
        return created(
                key,
                user,
                "delivery.exchange",
                request,
                () -> returnService.exchange(command, key.toString(), canCorrectRecords, user.id()));
    }

    /**
     * 매입·선발주 문서 또는 발주 외 입고로 들어온 자사 정상·검수 대기·불량 재고를 공급사에 돌려보낸다(SUPPLIER_RETURN). 들어와 남은 수량보다 많으면 400 {@code
     * RETURN_EXCEEDS_DELIVERED}. 교환 요청이면 문서 품목의 잔량이 다시 생기고, 환불이면 품목 수량이 준다. 시리얼 장비는 공급사 반품으로 끝난다.
     */
    @PostMapping("/supplier-return")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    ResponseEntity<ApiResponse<StockTransactionResponse>> supplierReturn(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody SupplierReturnRequest request) {
        SupplierReturnCommand command = command(request);
        boolean canCorrectRecords = user.permissions().contains(RECORD_CORRECT);
        return created(
                key,
                user,
                "delivery.supplier-return",
                request,
                () -> returnService.supplierReturn(command, key.toString(), canCorrectRecords, user.id()));
    }

    @SuppressWarnings("unchecked")
    private ResponseEntity<ApiResponse<StockTransactionResponse>> created(
            UUID key, LoginUser user, String operation, Object request, Supplier<UUID> work) {
        return (ResponseEntity<ApiResponse<StockTransactionResponse>>) idempotency.execute(
                key,
                user.id(),
                operation,
                request,
                () -> ResponseEntity.status(HttpStatus.CREATED)
                        .body(ApiResponse.created(transactions.find(work.get()))));
    }

    private static CustomerReturnCommand command(CustomerReturnRequest request) {
        List<CustomerReturnCommand.Line> lines = new ArrayList<>();
        for (int i = 0; i < request.lines().size(); i++) {
            CustomerReturnRequest.CustomerReturnLine line = request.lines().get(i);
            String field = "lines[" + i + "]";
            if ((line.equipmentId() == null) == (line.deliveryLineId() == null)) {
                throw BusinessException.invalidField(
                        field, "ONE_OF", "장비(equipmentId) 또는 납품 품목(deliveryLineId) 중 하나를 고릅니다");
            }
            if (line.equipmentId() != null) {
                if (line.quantity() != null && line.quantity() != 1) {
                    throw BusinessException.invalidField(field + ".quantity", "SERIAL_ONE", "장비 줄은 수량이 1입니다");
                }
                lines.add(new CustomerReturnCommand.Line(line.equipmentId(), null, 1));
            } else {
                if (line.quantity() == null) {
                    throw BusinessException.invalidField(field + ".quantity", "REQUIRED", "반품 수량을 넣습니다");
                }
                lines.add(new CustomerReturnCommand.Line(null, line.deliveryLineId(), line.quantity()));
            }
        }
        return new CustomerReturnCommand(
                request.businessDate(), request.locationId(), request.reason(), request.note(), lines);
    }

    private static SupplierReturnCommand command(SupplierReturnRequest request) {
        boolean document = request.purchaseDocumentId() != null;
        if (document == (request.unplannedReceiptId() != null)) {
            throw BusinessException.invalidField(
                    "purchaseDocumentId",
                    "ONE_OF",
                    "매입 문서(purchaseDocumentId) 또는 발주 외 입고(unplannedReceiptId) 중 하나를 고릅니다");
        }
        List<SupplierReturnCommand.Line> lines = new ArrayList<>();
        for (int i = 0; i < request.lines().size(); i++) {
            SupplierReturnRequest.SupplierReturnLine line = request.lines().get(i);
            if (document && line.tradeLineId() == null) {
                throw BusinessException.invalidField("lines[" + i + "].tradeLineId", "REQUIRED", "문서 품목을 고릅니다");
            }
            if (!document && line.productId() == null) {
                throw BusinessException.invalidField("lines[" + i + "].productId", "REQUIRED", "제품을 고릅니다");
            }
            lines.add(new SupplierReturnCommand.Line(
                    document ? line.tradeLineId() : null,
                    document ? null : line.productId(),
                    line.locationId(),
                    line.stockCondition() == null ? StockCondition.AVAILABLE : line.stockCondition(),
                    line.quantity(),
                    line.equipmentIds() == null ? List.of() : line.equipmentIds()));
        }
        return new SupplierReturnCommand(
                request.businessDate(),
                request.purchaseDocumentId(),
                request.unplannedReceiptId(),
                request.reasonCode().name(),
                request.reason(),
                request.note(),
                lines);
    }
}
