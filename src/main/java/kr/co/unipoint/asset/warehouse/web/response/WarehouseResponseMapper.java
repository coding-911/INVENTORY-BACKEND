package kr.co.unipoint.asset.warehouse.web.response;

import kr.co.unipoint.asset.common.api.CommonMapperConfig;
import kr.co.unipoint.asset.warehouse.application.LocationView;
import kr.co.unipoint.asset.warehouse.application.WarehouseView;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/** 창고·위치 조회 결과 → 응답 (docs/dev/conventions.md 3절). */
@Mapper(config = CommonMapperConfig.class)
public interface WarehouseResponseMapper {

    @Mapping(target = "isActive", source = "active")
    WarehouseResponse toResponse(WarehouseView warehouse);

    @Mapping(target = "isActive", source = "active")
    LocationResponse toResponse(LocationView location);

    LocationResponse.WarehouseRef toResponse(LocationView.WarehouseRef warehouse);

    LocationResponse.PartnerRef toResponse(LocationView.PartnerRef partner);
}
