package kr.co.unipoint.asset.allocation.web.response;

import kr.co.unipoint.asset.allocation.application.AllocationView;
import kr.co.unipoint.asset.allocation.application.AvailableView;
import kr.co.unipoint.asset.common.api.CommonMapperConfig;
import org.mapstruct.Mapper;

/** 배정 조회 결과 → 응답 (docs/dev/conventions.md 3절). */
@Mapper(config = CommonMapperConfig.class)
public interface AllocationResponseMapper {

    AllocationResponse toResponse(AllocationView allocation);

    AllocationEventResponse toResponse(AllocationView.Event event);

    AvailableAllocationResponse toResponse(AvailableView available);

    AvailableAllocationResponse.AvailableOwnerResponse toResponse(AvailableView.Owner owner);

    AvailableAllocationResponse.AvailableEquipmentResponse toResponse(AvailableView.Equipment equipment);

    AvailableAllocationResponse.PlannedCandidateResponse toResponse(AvailableView.PlannedCandidate candidate);
}
