package kr.co.unipoint.asset.product.web;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.product.application.ProductFilter;
import kr.co.unipoint.asset.product.application.ProductService;
import kr.co.unipoint.asset.product.domain.ProductFields;
import kr.co.unipoint.asset.product.web.request.ProductCreateRequest;
import kr.co.unipoint.asset.product.web.request.ProductUpdateRequest;
import kr.co.unipoint.asset.product.web.request.ProductVersionRequest;
import kr.co.unipoint.asset.product.web.response.ProductChangeResponse;
import kr.co.unipoint.asset.product.web.response.ProductResponse;
import kr.co.unipoint.asset.product.web.response.ProductResponseMapper;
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

/**
 * 제품 목록·상세·등록·수정·삭제·사용 중지·다시 사용·변경 이력 (API 목록 "제품 …"). 조회는 로그인한 누구나, 등록·수정·삭제는 {@code PRODUCT_MANAGE},
 * 사용 중지·다시 사용은 {@code MASTER_MANAGE}, 변경 이력은 {@code AUDIT_VIEW} (권한 매트릭스 2절).
 */
@RestController
@RequestMapping("/api/v1/product")
class ProductController {

    private static final String RECORD_CORRECT = "RECORD_CORRECT";

    private final ProductService productService;
    private final ProductResponseMapper mapper;

    ProductController(ProductService productService, ProductResponseMapper mapper) {
        this.productService = productService;
        this.mapper = mapper;
    }

    /**
     * 삭제된 제품은 나오지 않는다. 발주·입고·대차에서 고를 때는 {@code isActive=true} (INV-70).
     *
     * @param keyword Item Code·제품명·모델명에 들어 있는 글자
     * @param categoryId 품목군 id, 여러 개 가능
     * @param isActive 없으면 둘 다
     * @param serialManaged 없으면 둘 다
     * @param pageable 정렬할 수 있는 항목: itemCode, productName, modelName, manufacturer, createdAt. 기본 itemCode 오름차순
     */
    @GetMapping
    ApiResponse<PageResponse<ProductResponse>> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) List<UUID> categoryId,
            @RequestParam(required = false) Boolean isActive,
            @RequestParam(required = false) Boolean serialManaged,
            @ParameterObject @SortDefault("itemCode") Pageable pageable) {
        return ApiResponse.ok(PageResponse.from(productService
                .list(new ProductFilter(keyword, categoryId, isActive, serialManaged), pageable)
                .map(mapper::toResponse)));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PRODUCT_MANAGE')")
    ApiResponse<ProductResponse> create(
            @AuthenticationPrincipal LoginUser user, @Valid @RequestBody ProductCreateRequest request) {
        ProductFields fields = new ProductFields(
                request.itemCode(),
                request.productName(),
                request.categoryId(),
                request.modelName(),
                request.manufacturer(),
                request.componentRole(),
                request.specification(),
                request.unit(),
                request.serialManaged(),
                request.note());
        return ApiResponse.created(mapper.toResponse(productService.create(fields, user.id())));
    }

    /** 삭제된 제품은 404. */
    @GetMapping("/{id}")
    ApiResponse<ProductResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(mapper.toResponse(productService.get(id)));
    }

    /** 이력 있는 제품의 Item Code 변경은 {@code RECORD_CORRECT}도 있어야 한다(없으면 403). */
    @PatchMapping("/{id}")
    @PreAuthorize("hasAuthority('PRODUCT_MANAGE')")
    ApiResponse<ProductResponse> update(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody ProductUpdateRequest request) {
        ProductFields fields = new ProductFields(
                request.itemCode(),
                request.productName(),
                request.categoryId(),
                request.modelName(),
                request.manufacturer(),
                request.componentRole(),
                request.specification(),
                request.unit(),
                request.serialManaged(),
                request.note());
        return ApiResponse.ok(mapper.toResponse(productService.update(
                id,
                request.version(),
                fields,
                request.reason(),
                user.permissions().contains(RECORD_CORRECT),
                user.id())));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('PRODUCT_MANAGE')")
    ApiResponse<Void> delete(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody ProductVersionRequest request) {
        productService.delete(id, request.version(), user.id());
        return ApiResponse.ok(null);
    }

    @PostMapping("/{id}/deactivate")
    @PreAuthorize("hasAuthority('MASTER_MANAGE')")
    ApiResponse<ProductResponse> deactivate(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody ProductVersionRequest request) {
        return ApiResponse.ok(mapper.toResponse(productService.deactivate(id, request.version(), user.id())));
    }

    @PostMapping("/{id}/activate")
    @PreAuthorize("hasAuthority('MASTER_MANAGE')")
    ApiResponse<ProductResponse> activate(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody ProductVersionRequest request) {
        return ApiResponse.ok(mapper.toResponse(productService.activate(id, request.version(), user.id())));
    }

    /** 바꾼 시각 최신순 고정. 정렬 파라미터는 받지 않는다. */
    @GetMapping("/{id}/change")
    @PreAuthorize("hasAuthority('AUDIT_VIEW')")
    ApiResponse<PageResponse<ProductChangeResponse>> changes(
            @PathVariable UUID id, @ParameterObject Pageable pageable) {
        return ApiResponse.ok(
                PageResponse.from(productService.changes(id, pageable).map(mapper::toResponse)));
    }
}
