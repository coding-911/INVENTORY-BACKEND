package kr.co.unipoint.asset.product.web.response;

import kr.co.unipoint.asset.common.api.CommonMapperConfig;
import kr.co.unipoint.asset.product.application.ProductChangeView;
import kr.co.unipoint.asset.product.application.ProductView;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/** 제품 조회 결과 → 응답 (docs/dev/conventions.md 3절). */
@Mapper(config = CommonMapperConfig.class)
public interface ProductResponseMapper {

    @Mapping(target = "isActive", source = "active")
    ProductResponse toResponse(ProductView product);

    ProductChangeResponse toResponse(ProductChangeView change);
}
