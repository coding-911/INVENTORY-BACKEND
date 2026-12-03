package kr.co.unipoint.asset.warehouse.web;

import jakarta.validation.Valid;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.user.api.LoginUser;
import kr.co.unipoint.asset.warehouse.application.WarehouseFilter;
import kr.co.unipoint.asset.warehouse.application.WarehouseService;
import kr.co.unipoint.asset.warehouse.domain.WarehouseFields;
import kr.co.unipoint.asset.warehouse.web.request.WarehouseCreateRequest;
import kr.co.unipoint.asset.warehouse.web.request.WarehouseUpdateRequest;
import kr.co.unipoint.asset.warehouse.web.request.WarehouseVersionRequest;
import kr.co.unipoint.asset.warehouse.web.response.WarehouseResponse;
import kr.co.unipoint.asset.warehouse.web.response.WarehouseResponseMapper;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.SortDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 창고 목록·상세·등록·수정·삭제 (API 목록 "창고 …"). 조회는 로그인한 누구나, 나머지는 {@code MASTER_MANAGE} (권한 매트릭스 2절). */
@RestController
@RequestMapping("/api/v1/warehouse")
class WarehouseController {

    private final WarehouseService warehouseService;
    private final WarehouseResponseMapper mapper;

    WarehouseController(WarehouseService warehouseService, WarehouseResponseMapper mapper) {
        this.warehouseService = warehouseService;
        this.mapper = mapper;
    }

    /**
     * 삭제된 창고는 나오지 않는다. 고르는 화면은 {@code isActive=true}.
     *
     * @param keyword 창고 코드·이름에 들어 있는 글자
     * @param isActive 없으면 둘 다
     * @param pageable 정렬할 수 있는 항목: warehouseCode, warehouseName, createdAt. 기본 warehouseCode 오름차순
     */
    @GetMapping
    ApiResponse<PageResponse<WarehouseResponse>> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Boolean isActive,
            @ParameterObject @SortDefault("warehouseCode") Pageable pageable) {
        return ApiResponse.ok(PageResponse.from(warehouseService
                .list(new WarehouseFilter(keyword, isActive), pageable)
                .map(mapper::toResponse)));
    }

    /** 창고 코드가 겹치면(삭제된 창고 포함) 400 {@code WAREHOUSE_CODE_DUPLICATE}. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('MASTER_MANAGE')")
    ApiResponse<WarehouseResponse> create(
            @AuthenticationPrincipal LoginUser user, @Valid @RequestBody WarehouseCreateRequest request) {
        WarehouseFields fields = new WarehouseFields(
                request.warehouseCode(), request.warehouseName(), request.address(), null, request.note());
        return ApiResponse.created(mapper.toResponse(warehouseService.create(fields, user.id())));
    }

    /** 삭제된 창고는 404. */
    @GetMapping("/{id}")
    ApiResponse<WarehouseResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(mapper.toResponse(warehouseService.get(id)));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasAuthority('MASTER_MANAGE')")
    ApiResponse<WarehouseResponse> update(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody WarehouseUpdateRequest request) {
        WarehouseFields fields = new WarehouseFields(
                request.warehouseCode(),
                request.warehouseName(),
                request.address(),
                request.isActive(),
                request.note());
        return ApiResponse.ok(mapper.toResponse(warehouseService.update(id, request.version(), fields, user.id())));
    }

    /** 위치가 하나라도 있으면(삭제된 위치 포함) 400 {@code WAREHOUSE_IN_USE}. */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('MASTER_MANAGE')")
    ApiResponse<Void> delete(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody WarehouseVersionRequest request) {
        warehouseService.delete(id, request.version(), user.id());
        return ApiResponse.ok(null);
    }
}
