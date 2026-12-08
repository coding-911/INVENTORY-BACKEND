package kr.co.unipoint.asset.allocation.web.response;

import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.allocation.application.Refs.EquipmentRef;
import kr.co.unipoint.asset.allocation.application.Refs.LocationRef;
import kr.co.unipoint.asset.allocation.application.Refs.PartnerRef;
import kr.co.unipoint.asset.allocation.application.Refs.ProjectRef;
import kr.co.unipoint.asset.allocation.application.Refs.TradeLineRef;
import kr.co.unipoint.asset.inventory.api.OwnerType;

/**
 * 배정 가능 수량·장비. 자사 창고 정상 재고만 센다(INV-35).
 *
 * @param availableQuantity 고른 소유(없으면 모든 소유)의 배정 가능 수량 합
 * @param owners 소유마다 정상 재고·배정·배정 가능 수량. 자사가 먼저
 * @param equipment 시리얼 제품이면 정상·배정되지 않은 장비(고른 소유만). 아니면 빈 목록
 * @param plannedCandidates 예정 배정할 수 있는 확정 매입·선발주 품목(창고 경유, 잔량 마감 전, 남은 잔량 있음). 오래된 문서부터
 */
public record AvailableAllocationResponse(
        UUID productId,
        long availableQuantity,
        List<AvailableOwnerResponse> owners,
        List<AvailableEquipmentResponse> equipment,
        List<PlannedCandidateResponse> plannedCandidates) {

    /**
     * @param project 발주 문서의 프로젝트
     * @param remainingQuantity 발주 잔량(수량 − 기준일 이전 처리 − 처리 − 마감)
     * @param plannedAllocated 활성 예정 배정의 남은 수량 합. 더 배정할 수 있는 수량 = 잔량 − 이 값
     */
    public record PlannedCandidateResponse(
            TradeLineRef tradeLine, ProjectRef project, int remainingQuantity, int plannedAllocated) {}

    /** @param availableQuantity 정상 재고 − 배정. 0 아래로 내려가지 않는다 */
    public record AvailableOwnerResponse(
            OwnerType ownerType,
            PartnerRef ownerPartner,
            long stockQuantity,
            long allocatedQuantity,
            long availableQuantity) {}

    public record AvailableEquipmentResponse(
            EquipmentRef equipment, OwnerType ownerType, PartnerRef ownerPartner, LocationRef location) {}
}
