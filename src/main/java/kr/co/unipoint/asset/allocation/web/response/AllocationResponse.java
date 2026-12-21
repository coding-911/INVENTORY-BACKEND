package kr.co.unipoint.asset.allocation.web.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.allocation.application.Refs.AllocationTargetRef;
import kr.co.unipoint.asset.allocation.application.Refs.EquipmentRef;
import kr.co.unipoint.asset.allocation.application.Refs.PartnerRef;
import kr.co.unipoint.asset.allocation.application.Refs.ProductRef;
import kr.co.unipoint.asset.allocation.application.Refs.TradeLineRef;
import kr.co.unipoint.asset.allocation.application.Refs.UserRef;
import kr.co.unipoint.asset.allocation.domain.AllocationAction;
import kr.co.unipoint.asset.allocation.domain.AllocationSource;
import kr.co.unipoint.asset.allocation.domain.AllocationStatus;
import kr.co.unipoint.asset.inventory.api.OwnerType;

/**
 * 응답 객체 {@code Allocation} (API 명세서 3절).
 *
 * @param sourceTradeLine 예정 배정과 입고로 전환된 배정의 출처 발주 품목, 보유 재고 배정이면 null
 * @param ownerPartner 타사 소유면 소유 업체, 아니면 null
 * @param equipment 장비 배정이면 그 장비, 아니면 null
 * @param remainingQuantity 활성이면 배정 수량 − 소진 수량, 아니면 0
 * @param updatedAt 바꾼 적이 없으면 null
 * @param lastAction 마지막 이력의 동작. 끝난 배정이 옮겨서 끝났는지({@code MOVE_OUT}) 풀어서 끝났는지({@code RELEASE}) 목록에서도 가린다
 * @param events 상세·바꾸기·해제 응답에만 넣는다(오래된 것부터). 목록에는 없다
 */
public record AllocationResponse(
        UUID id,
        AllocationTargetRef target,
        ProductRef product,
        AllocationSource sourceType,
        TradeLineRef sourceTradeLine,
        OwnerType ownerType,
        PartnerRef ownerPartner,
        EquipmentRef equipment,
        int quantity,
        int consumedQuantity,
        int remainingQuantity,
        AllocationStatus status,
        String note,
        UserRef createdBy,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        int version,
        AllocationAction lastAction,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<AllocationEventResponse> events) {}
