package kr.co.unipoint.asset.product.web;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.product.application.BundleFields;
import kr.co.unipoint.asset.product.application.BundleFilter;
import kr.co.unipoint.asset.product.application.BundleService;
import kr.co.unipoint.asset.product.web.request.BundleComponentRequest;
import kr.co.unipoint.asset.product.web.request.BundleCreateRequest;
import kr.co.unipoint.asset.product.web.request.BundleDeleteRequest;
import kr.co.unipoint.asset.product.web.request.BundleUpdateRequest;
import kr.co.unipoint.asset.product.web.response.BundleResponse;
import kr.co.unipoint.asset.product.web.response.BundleResponseMapper;
import kr.co.unipoint.asset.user.api.LoginUser;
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

/** 구성 묶음 목록·상세·만들기·수정·삭제 (API 목록 "구성 묶음 …"). 조회는 로그인한 누구나, 나머지는 {@code MASTER_MANAGE} (권한 매트릭스 2절). */
@RestController
@RequestMapping("/api/v1/product/bundle")
class BundleController {

    private final BundleService bundleService;
    private final BundleResponseMapper mapper;

    BundleController(BundleService bundleService, BundleResponseMapper mapper) {
        this.bundleService = bundleService;
        this.mapper = mapper;
    }

    /**
     * 삭제된 묶음은 나오지 않는다. 묶음 납품에서 고를 때는 {@code isActive=true}.
     *
     * @param keyword 묶음 코드·이름에 들어 있는 글자
     * @param productId 이 제품이 들어간 묶음
     * @param isActive 없으면 둘 다
     * @param pageable 정렬할 수 있는 항목: bundleCode, bundleName. 기본 bundleCode 오름차순
     */
    @GetMapping
    ApiResponse<PageResponse<BundleResponse>> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) UUID productId,
            @RequestParam(required = false) Boolean isActive,
            @ParameterObject @SortDefault("bundleCode") Pageable pageable) {
        return ApiResponse.ok(PageResponse.from(bundleService
                .list(new BundleFilter(keyword, productId, isActive), pageable)
                .map(mapper::toResponse)));
    }

    /** 삭제된 묶음은 404. */
    @GetMapping("/{id}")
    ApiResponse<BundleResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(mapper.toResponse(bundleService.get(id)));
    }

    /** 같은 구성품을 두 줄로 넣으면 400 {@code BUNDLE_COMPONENT_DUPLICATE}, 코드가 삭제된 것을 포함해 이미 있으면 {@code BUNDLE_CODE_DUPLICATE}. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('MASTER_MANAGE')")
    ApiResponse<BundleResponse> create(
            @AuthenticationPrincipal LoginUser user, @Valid @RequestBody BundleCreateRequest request) {
        BundleFields fields = new BundleFields(
                request.bundleCode(), request.bundleName(), request.note(), null, components(request.components()));
        return ApiResponse.created(mapper.toResponse(bundleService.create(fields, user.id())));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasAuthority('MASTER_MANAGE')")
    ApiResponse<BundleResponse> update(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody BundleUpdateRequest request) {
        BundleFields fields = new BundleFields(
                request.bundleCode(),
                request.bundleName(),
                request.note(),
                request.isActive(),
                request.components() == null ? null : components(request.components()));
        return ApiResponse.ok(mapper.toResponse(bundleService.update(id, request.version(), fields, user.id())));
    }

    /** 납품에 쓴 묶음은 400 {@code BUNDLE_HAS_HISTORY}(사용 중지로 대신). */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('MASTER_MANAGE')")
    ApiResponse<Void> delete(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody BundleDeleteRequest request) {
        bundleService.delete(id, request.version(), user.id());
        return ApiResponse.ok(null);
    }

    private static List<BundleFields.Component> components(List<BundleComponentRequest> components) {
        return components.stream()
                .map(c -> new BundleFields.Component(c.productId(), c.quantityPerSet()))
                .toList();
    }
}
