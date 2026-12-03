package kr.co.unipoint.asset.inventory.web.response;

import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.application.Refs.EquipmentRef;
import kr.co.unipoint.asset.inventory.application.Refs.LocationRef;
import kr.co.unipoint.asset.inventory.application.Refs.PartnerRef;
import kr.co.unipoint.asset.inventory.application.Refs.ProductRef;

/**
 * 응답 객체 {@code LedgerLine} (API 명세서 3절).
 *
 * @param quantityDelta 들어오면 +, 나가면 −. 시리얼 장비는 장비마다 ±1
 * @param equipment 시리얼 장비 줄이면 그 장비, 아니면 null
 * @param pairId 이동의 나가는 줄·들어오는 줄이 같은 값
 */
public record LedgerLineResponse(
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
        String note) {}
