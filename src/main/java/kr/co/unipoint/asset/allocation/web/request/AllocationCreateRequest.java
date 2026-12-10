package kr.co.unipoint.asset.allocation.web.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.OwnerType;

/**
 * 보유 재고 배정 요청. 수량 배정이면 {@code quantity}·{@code ownerType}, 장비 배정이면 {@code equipmentId}(소유는 장비를 따른다).
 *
 * @param projectId 진행 중인 프로젝트(스탁 제외). 차입 문서와 둘 중 하나만
 * @param loanDocumentId 차입 상환 배정이면 ① 방식의 진행 중인 차입 문서. 자사 소유만
 * @param ownerType 수량 배정에 필수. 장비 배정이면 보지 않는다
 * @param ownerPartnerId 타사 소유면 소유 업체
 * @param quantity 수량 배정에 필수. 장비 배정이면 비우거나 1
 * @param equipmentId 시리얼 장비 한 대
 */
public record AllocationCreateRequest(
        UUID projectId,
        UUID loanDocumentId,
        @NotNull UUID productId,
        OwnerType ownerType,
        UUID ownerPartnerId,
        @Positive Integer quantity,
        UUID equipmentId,
        String note) {}
