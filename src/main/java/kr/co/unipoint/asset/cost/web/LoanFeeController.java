package kr.co.unipoint.asset.cost.web;

import jakarta.validation.Valid;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.cost.application.LoanFeeService;
import kr.co.unipoint.asset.cost.web.request.LoanFeeRequest;
import kr.co.unipoint.asset.cost.web.response.CostResponseMapper;
import kr.co.unipoint.asset.cost.web.response.LoanFeeResponse;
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
 * 빌려준 대차의 대여료 (API 목록 "대여료", "대여료 넣기·고치기·비우기 (빌려준 경우)", INV-68). 보기는 {@code COST_VIEW}, 바꾸기는 {@code
 * STOCK_OPERATE} 그리고 {@code COST_EDIT}. 대차 문서 응답에는 넣지 않는다(cost가 loan을 본다).
 */
@RestController
@RequestMapping("/api/v1/cost/loan-fee/{loanDocumentId}")
class LoanFeeController {

    private final LoanFeeService service;
    private final CostResponseMapper mapper;

    LoanFeeController(LoanFeeService service, CostResponseMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    /** 대여료. 넣지 않았으면 금액 항목이 null. 없거나 삭제된 대차 404, 빌려준 대차가 아니면 400 {@code LOAN_STATE_INVALID}. */
    @GetMapping
    @PreAuthorize("hasAuthority('COST_VIEW')")
    ApiResponse<LoanFeeResponse> get(@PathVariable UUID loanDocumentId) {
        return ApiResponse.ok(mapper.toResponse(service.get(loanDocumentId)));
    }

    /** 넣거나 고치거나 비운다({@link LoanFeeService#change}). 귀속월이 마감된 대여료는 바꿀 수 없다(400 {@code PERIOD_CLOSED}). */
    @PatchMapping
    @PreAuthorize("hasAuthority('STOCK_OPERATE') and hasAuthority('COST_EDIT')")
    ApiResponse<LoanFeeResponse> change(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID loanDocumentId,
            @Valid @RequestBody LoanFeeRequest request) {
        return ApiResponse.ok(mapper.toResponse(service.change(
                loanDocumentId,
                request.amount(),
                request.currency(),
                request.exchangeRate(),
                request.exchangeRateDate(),
                request.attributionBasis(),
                request.attributionDate(),
                request.version(),
                request.reason(),
                user.id())));
    }
}
