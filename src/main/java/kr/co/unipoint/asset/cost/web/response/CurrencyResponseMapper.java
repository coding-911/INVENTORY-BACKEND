package kr.co.unipoint.asset.cost.web.response;

import java.util.List;
import kr.co.unipoint.asset.common.api.CommonMapperConfig;
import kr.co.unipoint.asset.cost.application.CurrencyView;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/** 통화 조회 결과 → 응답 (docs/dev/conventions.md 3절). */
@Mapper(config = CommonMapperConfig.class)
public interface CurrencyResponseMapper {

    @Mapping(target = "isActive", source = "active")
    CurrencyResponse toResponse(CurrencyView currency);

    List<CurrencyResponse> toResponses(List<CurrencyView> currencies);
}
