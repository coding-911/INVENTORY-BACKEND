package kr.co.unipoint.asset.inventory.application;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.AllocatableStock;
import kr.co.unipoint.asset.inventory.api.OwnedProduct;
import kr.co.unipoint.asset.inventory.api.SerialEquipments;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.Place;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.Stocked;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.domain.InventoryRecords;
import kr.co.unipoint.asset.inventory.domain.StockBalances;
import kr.co.unipoint.asset.inventory.domain.StockKey;
import org.springframework.stereotype.Component;

/** {@link AllocatableStock} 구현. 재고 행을 장비보다 먼저 잠가 원장 쓰기({@link StockLedger})와 잠금 순서가 같다. */
@Component
class LedgerAllocatableStock implements AllocatableStock {

    private final StockBalances balances;
    private final InventoryRecords records;
    private final SerialEquipments equipments;

    LedgerAllocatableStock(StockBalances balances, InventoryRecords records, SerialEquipments equipments) {
        this.balances = balances;
        this.records = records;
        this.equipments = equipments;
    }

    @Override
    public int lockAvailable(OwnedProduct owned) {
        List<StockKey> keys = balances.internalAvailable(List.of(owned));
        if (keys.isEmpty()) {
            return 0;
        }
        List<String> counting = records.countingNumbers(keys);
        if (!counting.isEmpty()) {
            throw new BusinessException(ErrorCode.STOCK_COUNT_LOCKED, null, "INV-48", Map.of("countNos", counting));
        }
        return balances.lock(keys).values().stream().mapToInt(Integer::intValue).sum();
    }

    @Override
    public Optional<StockedEquipment> lockEquipment(UUID equipmentId) {
        Place before = availablePlace(equipmentId);
        if (before == null) {
            return Optional.empty();
        }
        OwnedProduct owned = owned(before);
        int total = lockAvailable(owned);
        equipments.lock(List.of(equipmentId));
        Stocked after = equipments.placesOf(List.of(equipmentId)).get(equipmentId);
        if (after == null || !before.equals(after.place())) {
            return Optional.empty();
        }
        return Optional.of(new StockedEquipment(equipmentId, after.serialNo(), owned, before.locationId(), total));
    }

    /** 자사 창고 정상 재고에 있으면 그 자리, 아니면 null. */
    private Place availablePlace(UUID equipmentId) {
        Stocked stocked = equipments.placesOf(List.of(equipmentId)).get(equipmentId);
        if (stocked == null
                || stocked.place() == null
                || stocked.place().stockCondition() != StockCondition.AVAILABLE) {
            return null;
        }
        UUID locationId = stocked.place().locationId();
        return balances.internalLocations(List.of(locationId)).contains(locationId) ? stocked.place() : null;
    }

    private static OwnedProduct owned(Place place) {
        return new OwnedProduct(place.productId(), place.ownerType(), place.ownerPartnerId());
    }
}
