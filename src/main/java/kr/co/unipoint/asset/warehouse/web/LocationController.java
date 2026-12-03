package kr.co.unipoint.asset.warehouse.web;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.user.api.LoginUser;
import kr.co.unipoint.asset.warehouse.application.LocationFilter;
import kr.co.unipoint.asset.warehouse.application.LocationService;
import kr.co.unipoint.asset.warehouse.domain.LocationFields;
import kr.co.unipoint.asset.warehouse.domain.LocationType;
import kr.co.unipoint.asset.warehouse.web.request.LocationCreateRequest;
import kr.co.unipoint.asset.warehouse.web.request.LocationUpdateRequest;
import kr.co.unipoint.asset.warehouse.web.request.WarehouseVersionRequest;
import kr.co.unipoint.asset.warehouse.web.response.LocationResponse;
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

/**
 * 위치 목록·상세·등록·수정·삭제 (API 목록 "위치 …"). 자사 창고 안 위치와 외부 위치(수리처·대여처·고객사 현장)를 함께 다룬다. 조회는 로그인한 누구나,
 * 나머지는 {@code MASTER_MANAGE} (권한 매트릭스 2절).
 */
@RestController
@RequestMapping("/api/v1/warehouse/location")
class LocationController {

    private final LocationService locationService;
    private final WarehouseResponseMapper mapper;

    LocationController(LocationService locationService, WarehouseResponseMapper mapper) {
        this.locationService = locationService;
        this.mapper = mapper;
    }

    /**
     * 삭제된 위치는 나오지 않는다. 고르는 화면은 {@code isActive=true}.
     *
     * @param warehouseId 이 창고의 위치
     * @param locationType 유형, 여러 개 가능
     * @param partnerId 이 거래처가 상대 업체인 외부 위치
     * @param keyword 위치 코드·이름에 들어 있는 글자
     * @param isActive 없으면 둘 다
     * @param pageable 정렬할 수 있는 항목: locationCode, locationName, locationType, createdAt. 기본 locationCode 오름차순
     */
    @GetMapping
    ApiResponse<PageResponse<LocationResponse>> list(
            @RequestParam(required = false) UUID warehouseId,
            @RequestParam(required = false) List<LocationType> locationType,
            @RequestParam(required = false) UUID partnerId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Boolean isActive,
            @ParameterObject @SortDefault("locationCode") Pageable pageable) {
        LocationFilter filter = new LocationFilter(warehouseId, locationType, partnerId, keyword, isActive);
        return ApiResponse.ok(
                PageResponse.from(locationService.list(filter, pageable).map(mapper::toResponse)));
    }

    /**
     * 400: 위치 코드 겹침(삭제된 위치 포함) {@code LOCATION_CODE_DUPLICATE}, 유형과 창고·상대 업체가 맞지 않음 {@code LOCATION_TYPE_RULE}, 사용
     * 중지된 창고·거래처 {@code LOCATION_WAREHOUSE_INACTIVE}·{@code LOCATION_PARTNER_INACTIVE}, 없는 창고·거래처 {@code VALIDATION_FAILED}.
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('MASTER_MANAGE')")
    ApiResponse<LocationResponse> create(
            @AuthenticationPrincipal LoginUser user, @Valid @RequestBody LocationCreateRequest request) {
        LocationFields fields = new LocationFields(
                request.locationCode(),
                request.locationName(),
                request.locationType(),
                request.warehouseId(),
                request.partnerId(),
                request.zone(),
                request.rack(),
                request.shelf(),
                null,
                request.note());
        return ApiResponse.created(mapper.toResponse(locationService.create(fields, user.id())));
    }

    /** 삭제된 위치는 404. */
    @GetMapping("/{id}")
    ApiResponse<LocationResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(mapper.toResponse(locationService.get(id)));
    }

    /** 이력이 있는 위치의 유형·창고·상대 업체를 바꾸면 400 {@code LOCATION_HAS_HISTORY}. 나머지 오류는 등록과 같다. */
    @PatchMapping("/{id}")
    @PreAuthorize("hasAuthority('MASTER_MANAGE')")
    ApiResponse<LocationResponse> update(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody LocationUpdateRequest request) {
        LocationFields fields = new LocationFields(
                request.locationCode(),
                request.locationName(),
                request.locationType(),
                request.warehouseId(),
                request.partnerId(),
                request.zone(),
                request.rack(),
                request.shelf(),
                request.isActive(),
                request.note());
        return ApiResponse.ok(mapper.toResponse(locationService.update(id, request.version(), fields, user.id())));
    }

    /** 이력이 있으면 400 {@code LOCATION_HAS_HISTORY}. 쓰지 않는 위치는 사용 중지한다. */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('MASTER_MANAGE')")
    ApiResponse<Void> delete(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody WarehouseVersionRequest request) {
        locationService.delete(id, request.version(), user.id());
        return ApiResponse.ok(null);
    }
}
