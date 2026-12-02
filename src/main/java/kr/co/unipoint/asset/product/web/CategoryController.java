package kr.co.unipoint.asset.product.web;

import jakarta.validation.Valid;
import java.util.List;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.product.application.CategoryService;
import kr.co.unipoint.asset.product.web.request.CategoryCreateRequest;
import kr.co.unipoint.asset.product.web.response.CategoryResponse;
import kr.co.unipoint.asset.product.web.response.CategoryResponseMapper;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 품목군 목록·추가 (API 목록 "품목군 목록", "품목군 추가"). 목록은 로그인한 누구나, 추가는 {@code MASTER_MANAGE} (권한 매트릭스 2절). */
@RestController
@RequestMapping("/api/v1/product/category")
class CategoryController {

    private final CategoryService categoryService;
    private final CategoryResponseMapper mapper;

    CategoryController(CategoryService categoryService, CategoryResponseMapper mapper) {
        this.categoryService = categoryService;
        this.mapper = mapper;
    }

    /** @param isActive 없으면 둘 다 */
    @GetMapping
    ApiResponse<List<CategoryResponse>> list(@RequestParam(required = false) Boolean isActive) {
        return ApiResponse.ok(mapper.toResponses(categoryService.list(isActive)));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('MASTER_MANAGE')")
    ApiResponse<CategoryResponse> add(@Valid @RequestBody CategoryCreateRequest request) {
        return ApiResponse.created(
                mapper.toResponse(categoryService.add(request.code(), request.name(), request.sortOrder())));
    }
}
