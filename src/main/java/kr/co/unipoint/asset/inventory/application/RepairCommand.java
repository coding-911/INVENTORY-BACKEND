package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockCondition;

/** 수리 보내기·받기 입력. */
public final class RepairCommand {

    private RepairCommand() {}

    /**
     * 수리 보내기.
     *
     * @param repairLocationId 수리처(외부 위치, 유형 REPAIR)
     */
    public record Out(LocalDate businessDate, UUID repairLocationId, String note, List<OutLine> lines) {

        public Out {
            lines = List.copyOf(lines);
        }
    }

    /**
     * @param stockCondition 정상 또는 불량
     * @param equipmentIds 시리얼 제품이면 보낼 장비(수량만큼). 아니면 비운다
     */
    public record OutLine(
            UUID productId,
            UUID fromLocationId,
            StockCondition stockCondition,
            OwnerType ownerType,
            UUID ownerPartnerId,
            int quantity,
            List<UUID> equipmentIds) {

        public OutLine {
            equipmentIds = equipmentIds == null ? List.of() : List.copyOf(equipmentIds);
        }
    }

    /**
     * 수리 받기.
     *
     * @param repairLocationId 수리처(외부 위치, 유형 REPAIR). 그 수리처의 수리 중 재고에서 받는다
     * @param toLocationId 받을 자사 창고 위치. 검수 대기로 들어온다
     * @param sourceTransactionId 원래 수리 보낸 처리(또는 수리처 초기 재고). 없으면 null. 처리 묶음 출처로 남긴다
     */
    public record In(
            LocalDate businessDate,
            UUID repairLocationId,
            UUID toLocationId,
            UUID sourceTransactionId,
            String note,
            List<InLine> lines) {

        public In {
            lines = List.copyOf(lines);
        }
    }

    /** @param equipment 시리얼 제품이면 돌아온 장비(수량만큼). 아니면 비운다 */
    public record InLine(
            UUID productId, OwnerType ownerType, UUID ownerPartnerId, int quantity, List<Returned> equipment) {

        public InLine {
            equipment = equipment == null ? List.of() : List.copyOf(equipment);
        }
    }

    /**
     * 수리처에서 돌아온 장비.
     *
     * @param equipmentId 보냈던 장비
     * @param newSerialNo 다른 시리얼로 돌아왔으면 그 시리얼. 같은 장비면 null
     */
    public record Returned(UUID equipmentId, String newSerialNo) {}
}
