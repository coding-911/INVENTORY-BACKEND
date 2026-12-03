package kr.co.unipoint.asset.inventory.web;

import jakarta.validation.Valid;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.inventory.application.CutoverService;
import kr.co.unipoint.asset.inventory.web.request.CutoverUpdateRequest;
import kr.co.unipoint.asset.inventory.web.response.CutoverResponse;
import kr.co.unipoint.asset.inventory.web.response.InventoryResponseMapper;
import kr.co.unipoint.asset.user.api.LoginUser;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 기준일 조회·정하기 (API 목록 "기준일 조회", "기준일 정하기"). 조회는 로그인한 누구나, 정하기는 {@code STOCK_ADJUST}. */
@RestController
@RequestMapping("/api/v1/inventory/cutover")
class CutoverController {

    private final CutoverService cutoverService;
    private final InventoryResponseMapper mapper;

    CutoverController(CutoverService cutoverService, InventoryResponseMapper mapper) {
        this.cutoverService = cutoverService;
        this.mapper = mapper;
    }

    @GetMapping
    ApiResponse<CutoverResponse> get() {
        return ApiResponse.ok(mapper.toResponse(cutoverService.get()));
    }

    /** 초기 재고·기준일 이전 납품 장비가 있거나 마감된 달이 있으면 400 {@code CUTOVER_LOCKED}. */
    @PatchMapping
    @PreAuthorize("hasAuthority('STOCK_ADJUST')")
    ApiResponse<CutoverResponse> set(
            @AuthenticationPrincipal LoginUser user, @Valid @RequestBody CutoverUpdateRequest request) {
        return ApiResponse.ok(
                mapper.toResponse(cutoverService.set(request.cutoverDate(), request.version(), user.id())));
    }
}
