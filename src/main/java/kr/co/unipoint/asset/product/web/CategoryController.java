package kr.co.unipoint.asset.product.web;

import java.util.List;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.product.application.CategoryService;
import kr.co.unipoint.asset.product.web.response.CategoryResponse;
import kr.co.unipoint.asset.product.web.response.CategoryResponseMapper;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 품목군 목록 (API 목록 "품목군 목록"). 로그인한 누구나. */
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
}
