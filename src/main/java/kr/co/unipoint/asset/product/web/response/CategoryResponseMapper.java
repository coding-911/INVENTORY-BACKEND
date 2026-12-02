package kr.co.unipoint.asset.product.web.response;

import java.util.List;
import kr.co.unipoint.asset.common.api.CommonMapperConfig;
import kr.co.unipoint.asset.product.application.CategoryView;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/** 품목군 조회 결과 → 응답 (docs/dev/conventions.md 3절). */
@Mapper(config = CommonMapperConfig.class)
public interface CategoryResponseMapper {

    @Mapping(target = "isActive", source = "active")
    CategoryResponse toResponse(CategoryView category);

    List<CategoryResponse> toResponses(List<CategoryView> categories);
}
