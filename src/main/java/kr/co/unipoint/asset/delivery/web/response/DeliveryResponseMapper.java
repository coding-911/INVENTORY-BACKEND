package kr.co.unipoint.asset.delivery.web.response;

import kr.co.unipoint.asset.common.api.CommonMapperConfig;
import kr.co.unipoint.asset.delivery.application.DeliveryView;
import org.mapstruct.Mapper;

/** 납품 회차 조회 결과 → 응답 (docs/dev/conventions.md 3절). */
@Mapper(config = CommonMapperConfig.class)
public interface DeliveryResponseMapper {

    DeliveryResponse toResponse(DeliveryView delivery);

    DeliveryLineResponse toResponse(DeliveryView.Line line);
}
