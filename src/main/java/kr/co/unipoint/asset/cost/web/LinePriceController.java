package kr.co.unipoint.asset.cost.web;

import jakarta.validation.Valid;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.cost.application.LinePriceChange;
import kr.co.unipoint.asset.cost.application.LinePriceService;
import kr.co.unipoint.asset.cost.web.request.LinePriceRequest;
import kr.co.unipoint.asset.cost.web.response.CostResponseMapper;
import kr.co.unipoint.asset.cost.web.response.TradeDocumentPricesResponse;
import kr.co.unipoint.asset.user.api.LoginUser;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 거래 문서 품목 단가 (API 목록 "거래 문서 품목 단가 넣기·고치기·비우기", "거래 문서 품목 단가"). 금액은 거래 문서 응답에 넣지 않고 이 API로만 준다: 보기는
 * {@code COST_VIEW}, 바꾸기는 {@code DOCUMENT_MANAGE} 그리고 {@code COST_EDIT} (권한 매트릭스 1.4, INV-50·83).
 */
@RestController
@RequestMapping("/api/v1/cost/trade-document/{id}/line-price")
class LinePriceController {

    private final LinePriceService service;
    private final CostResponseMapper mapper;

    LinePriceController(LinePriceService service, CostResponseMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    /** 빼지 않은 품목마다 단가와 원화 환산 금액, 귀속월과 마감 여부. 없거나 삭제된 문서면 404. */
    @GetMapping
    @PreAuthorize("hasAuthority('COST_VIEW')")
    ApiResponse<TradeDocumentPricesResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(mapper.toResponse(service.get(id)));
    }

    /**
     * 보낸 품목의 단가를 넣거나 고치거나 비운다({@link LinePriceService#change}). 작성 중·확정·완료 문서에서 되고 취소된 문서는 400 {@code
     * TRADE_DOCUMENT_STATE_INVALID}. 귀속월이 마감된 단가는 바꾸거나 비울 수 없다(400 {@code PERIOD_CLOSED}). 문서의 품목 단가 전체를 돌려준다.
     */
    @PatchMapping
    @PreAuthorize("hasAuthority('DOCUMENT_MANAGE') and hasAuthority('COST_EDIT')")
    ApiResponse<TradeDocumentPricesResponse> change(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody LinePriceRequest request) {
        return ApiResponse.ok(mapper.toResponse(service.change(
                id,
                request.lines().stream()
                        .map(line -> new LinePriceChange(
                                line.tradeLineId(),
                                line.unitPrice(),
                                line.currency(),
                                line.exchangeRate(),
                                line.exchangeRateDate(),
                                line.taxType(),
                                line.attributionBasis(),
                                line.attributionDate(),
                                line.version()))
                        .toList(),
                request.reason(),
                user.id())));
    }
}
