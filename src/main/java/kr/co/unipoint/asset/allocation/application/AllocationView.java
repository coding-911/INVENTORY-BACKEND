package kr.co.unipoint.asset.allocation.application;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import kr.co.unipoint.asset.allocation.application.Refs.AllocationRef;
import kr.co.unipoint.asset.allocation.application.Refs.AllocationTargetRef;
import kr.co.unipoint.asset.allocation.application.Refs.AllocationTransactionRef;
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
 * 배정 하나 (응답 객체 {@code Allocation}, API 명세서 3절).
 *
 * @param sourceTradeLine 예정 배정과 입고로 전환된 배정의 출처 발주 품목, 보유 재고 배정이면 null
 * @param ownerPartner 타사 소유면 소유 업체, 아니면 null
 * @param equipment 장비 배정이면 그 장비, 아니면 null
 * @param remainingQuantity 활성이면 배정 수량 − 소진 수량, 아니면 0
 * @param lastAction 마지막 이력의 동작. 끝난 배정이 옮겨서 끝났는지({@code MOVE_OUT}) 풀어서 끝났는지({@code RELEASE}) 목록에서도 가린다
 * @param events 상세에만 넣는다(오래된 것부터). 목록은 null
 */
public record AllocationView(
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
        List<Event> events) {

    /** 대상의 차입 문서 id. 상세면 이력의 상대 배정까지. */
    public Stream<UUID> loanDocumentIds() {
        Stream<AllocationTargetRef> targets = Stream.concat(
                Stream.of(target),
                events == null
                        ? Stream.empty()
                        : events.stream()
                                .filter(e -> e.relatedAllocation() != null)
                                .map(e -> e.relatedAllocation().target()));
        return targets.filter(t -> t.loanDocument() != null)
                .map(t -> t.loanDocument().id());
    }

    /** 대차 번호를 채운다. */
    public AllocationView withLoanNos(Map<UUID, String> loanNos) {
        return new AllocationView(
                id,
                target.withLoanNo(loanNos),
                product,
                sourceType,
                sourceTradeLine,
                ownerType,
                ownerPartner,
                equipment,
                quantity,
                consumedQuantity,
                remainingQuantity,
                status,
                note,
                createdBy,
                createdAt,
                updatedAt,
                version,
                lastAction,
                events == null
                        ? null
                        : events.stream()
                                .map(e -> e.relatedAllocation() == null
                                        ? e
                                        : new Event(
                                                e.action(),
                                                e.quantity(),
                                                e.reason(),
                                                e.actedBy(),
                                                e.actedAt(),
                                                new AllocationRef(
                                                        e.relatedAllocation().id(),
                                                        e.relatedAllocation()
                                                                .target()
                                                                .withLoanNo(loanNos),
                                                        e.relatedAllocation().sourceType()),
                                                e.transaction()))
                                .toList());
    }

    public AllocationView withEvents(List<Event> list) {
        return new AllocationView(
                id,
                target,
                product,
                sourceType,
                sourceTradeLine,
                ownerType,
                ownerPartner,
                equipment,
                quantity,
                consumedQuantity,
                remainingQuantity,
                status,
                note,
                createdBy,
                createdAt,
                updatedAt,
                version,
                lastAction,
                List.copyOf(list));
    }

    /**
     * 배정 이력 한 줄. 수량의 뜻은 {@link AllocationAction}.
     *
     * @param relatedAllocation 옮김·전환이면 상대 배정(내보냄·전환 전 = 새 배정, 받음·전환 뒤 = 원래 배정), 아니면 null
     * @param transaction 재고 처리가 만든 이력이면 그 처리 묶음(되돌린 줄은 취소된 원래 묶음), 아니면 null
     */
    public record Event(
            AllocationAction action,
            int quantity,
            String reason,
            UserRef actedBy,
            OffsetDateTime actedAt,
            AllocationRef relatedAllocation,
            AllocationTransactionRef transaction) {}
}
