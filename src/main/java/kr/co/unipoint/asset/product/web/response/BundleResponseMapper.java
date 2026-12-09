package kr.co.unipoint.asset.product.web.response;

import kr.co.unipoint.asset.common.api.CommonMapperConfig;
import kr.co.unipoint.asset.product.application.BundleView;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/** 구성 묶음 조회 결과 → 응답 (docs/dev/conventions.md 3절). */
@Mapper(config = CommonMapperConfig.class)
public interface BundleResponseMapper {

    @Mapping(target = "isActive", source = "active")
    BundleResponse toResponse(BundleView bundle);
}
