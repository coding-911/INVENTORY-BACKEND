package kr.co.unipoint.asset.inventory.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.MinDate;
import kr.co.unipoint.asset.inventory.api.OwnerType;

/**
 * 수리 받기 요청 (API 목록 "수리 받기 (다른 시리얼 포함)"). 그 수리처의 수리 중 재고에서 받아 자사 창고에 검수 대기로 넣는다.
 *
 * @param repairLocationId 수리처(외부 위치, 유형 REPAIR)
 * @param toLocationId 받을 자사 창고 위치
 * @param sourceTransactionId 원래 수리 보낸 처리(또는 수리처 초기 재고). 선택. 처리 묶음 출처로 남는다
 */
public record RepairInRequest(
        @NotNull @MinDate LocalDate businessDate,
        @NotNull UUID repairLocationId,
        @NotNull UUID toLocationId,
        UUID sourceTransactionId,
        String note,
        @NotEmpty List<@NotNull @Valid RepairInLine> lines) {

    /**
     * @param ownerType 없으면 OWN
     * @param equipment 시리얼 제품이면 돌아온 장비(수량만큼). 아니면 비운다
     */
    public record RepairInLine(
            @NotNull UUID productId,
            OwnerType ownerType,
            UUID ownerPartnerId,
            @NotNull @Positive Integer quantity,
            List<@NotNull @Valid ReturnedEquipment> equipment) {}

    /**
     * @param equipmentId 보냈던 장비
     * @param newSerialNo 다른 시리얼로 돌아왔으면 그 시리얼. 원래 장비는 교체됨으로 끝나고 새 장비가 만들어진다
     */
    public record ReturnedEquipment(
            @NotNull UUID equipmentId, @Size(max = 100) String newSerialNo) {}
}
