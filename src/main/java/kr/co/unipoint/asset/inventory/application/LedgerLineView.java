package kr.co.unipoint.asset.inventory.application;

import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.application.Refs.EquipmentRef;
import kr.co.unipoint.asset.inventory.application.Refs.LocationRef;
import kr.co.unipoint.asset.inventory.application.Refs.PartnerRef;
import kr.co.unipoint.asset.inventory.application.Refs.ProductRef;

/**
 * 원장 줄 (응답 객체 {@code LedgerLine}, API 명세서 3절).
 *
 * @param quantityDelta 들어오면 +, 나가면 −. 시리얼 장비는 장비마다 ±1
 * @param equipment 시리얼 장비 줄이면 그 장비, 아니면 null
 * @param pairId 이동의 나가는 줄·들어오는 줄이 같은 값
 * @param itemCodeSnapshot 처리할 때의 Item Code
 * @param productNameSnapshot 처리할 때의 제품명
 */
public record LedgerLineView(
        UUID id,
        int lineNo,
        ProductRef product,
        LocationRef location,
        StockCondition stockCondition,
        OwnerType ownerType,
        PartnerRef ownerPartner,
        int quantityDelta,
        EquipmentRef equipment,
        UUID pairId,
        UUID tradeLineId,
        UUID reversalOfEntryId,
        String itemCodeSnapshot,
        String productNameSnapshot,
        String note) {

    LedgerLineView withSerial(Map<UUID, String> serials) {
        if (equipment == null) {
            return this;
        }
        return new LedgerLineView(
                id,
                lineNo,
                product,
                location,
                stockCondition,
                ownerType,
                ownerPartner,
                quantityDelta,
                new EquipmentRef(equipment.id(), serials.get(equipment.id())),
                pairId,
                tradeLineId,
                reversalOfEntryId,
                itemCodeSnapshot,
                productNameSnapshot,
                note);
    }
}
