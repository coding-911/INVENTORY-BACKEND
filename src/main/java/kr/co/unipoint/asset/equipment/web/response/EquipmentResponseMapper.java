package kr.co.unipoint.asset.equipment.web.response;

import kr.co.unipoint.asset.common.api.CommonMapperConfig;
import kr.co.unipoint.asset.equipment.application.EquipmentEventView;
import kr.co.unipoint.asset.equipment.application.EquipmentView;
import org.mapstruct.Mapper;

/** 장비 조회 결과 → 응답 (docs/dev/conventions.md 3절). */
@Mapper(config = CommonMapperConfig.class)
public interface EquipmentResponseMapper {

    EquipmentResponse toResponse(EquipmentView equipment);

    EquipmentEventResponse toResponse(EquipmentEventView event);
}
