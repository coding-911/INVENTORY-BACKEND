package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.InventoryCommands;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.Issue;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.IssueLine;
import kr.co.unipoint.asset.inventory.api.LoanStock;
import kr.co.unipoint.asset.inventory.api.LoanStock.ThirdPartyOut;
import kr.co.unipoint.asset.inventory.api.OwnedProduct;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.SerialEquipments;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.DeliveryEvent;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.EquipmentAt;
import kr.co.unipoint.asset.inventory.api.StockAllocations;
import kr.co.unipoint.asset.inventory.api.StockAllocations.IssuedStock;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.domain.LedgerEntry;
import kr.co.unipoint.asset.inventory.domain.StockKey;
import kr.co.unipoint.asset.inventory.domain.StockPosting;
import kr.co.unipoint.asset.inventory.domain.StockTransaction;
import kr.co.unipoint.asset.inventory.domain.TransactionType;
import kr.co.unipoint.asset.product.api.ProductLookup;
import kr.co.unipoint.asset.product.api.ProductSnapshot;
import kr.co.unipoint.asset.warehouse.api.LocationLookup;
import kr.co.unipoint.asset.warehouse.api.LocationSnapshot;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * 창고 출고({@link InventoryCommands#issue}, 재고 원장 처리 규칙 4절 ISSUE). 검사 순서와 오류는 인터페이스를 본다. 실사 잠금 뒤 재고 행을 잠그기 전에 그
 * 프로젝트의 보유 배정을 먼저 소진하고({@link StockAllocations#consumeForIssue}), 남은 수량은 배정되지 않은 재고에서 낸다(INV-36). 정상 재고만 내보내고, 사용 중지된 제품·위치의
 * 재고도 내보낼 수 있다(INV-70은 새로 들이는 것만 막는다).
 */
@Component
class InventoryIssues {

    private final StockLedger ledger;
    private final ProductLookup products;
    private final LocationLookup locations;
    private final SerialEquipments equipments;
    private final ObjectProvider<StockAllocations> allocations;
    private final ObjectProvider<LoanStock> loans;

    InventoryIssues(
            StockLedger ledger,
            ProductLookup products,
            LocationLookup locations,
            SerialEquipments equipments,
            ObjectProvider<StockAllocations> allocations,
            ObjectProvider<LoanStock> loans) {
        this.ledger = ledger;
        this.products = products;
        this.locations = locations;
        this.equipments = equipments;
        this.allocations = allocations;
        this.loans = loans;
    }

    /** @param site 임시 설치 납품 전환이면 true: 고객사 현장의 타사 소유 재고만 낸다 */
    UUID issue(Issue issue, String requestId, boolean canCorrectRecords, UUID actorId, boolean site) {
        LocalDate date = issue.businessDate();
        ledger.checkDate(date, canCorrectRecords);
        List<IssueLine> lines = issue.lines();
        List<StockKey> keys = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            IssueLine line = lines.get(i);
            keys.add(StockKey.of(
                    line.productId(),
                    line.locationId(),
                    StockCondition.AVAILABLE,
                    line.ownerType(),
                    line.ownerPartnerId(),
                    "lines[" + i + "].ownerPartnerId"));
        }
        Map<UUID, ProductSnapshot> productById = products.lockForStock(
                lines.stream().map(IssueLine::productId).distinct().toList());
        Set<UUID> seenEquipment = new HashSet<>();
        for (int i = 0; i < lines.size(); i++) {
            IssueLine line = lines.get(i);
            ProductSnapshot product = productById.get(line.productId());
            if (product == null) {
                throw BusinessException.invalidField("lines[" + i + "].productId", "NOT_FOUND", "없는 제품입니다");
            }
            checkEquipmentCount(product, line, i, seenEquipment);
        }
        Map<UUID, LocationSnapshot> locationById = locations.lockForStock(
                lines.stream().map(IssueLine::locationId).distinct().toList());
        for (int i = 0; i < lines.size(); i++) {
            LocationSnapshot location = locationById.get(lines.get(i).locationId());
            String field = "lines[" + i + "].locationId";
            if (location == null) {
                throw BusinessException.invalidField(field, "NOT_FOUND", "없는 위치입니다");
            }
            if (site) {
                if (!LocationSnapshot.CUSTOMER_SITE.equals(location.locationType())) {
                    throw BusinessException.invalidField(field, "NOT_CUSTOMER_SITE", "고객사 현장 위치에서만 납품으로 바꿀 수 있습니다");
                }
                if (lines.get(i).ownerType() != OwnerType.THIRD_PARTY) {
                    throw BusinessException.invalidField(
                            "lines[" + i + "].ownerType", "NOT_THIRD_PARTY", "임시 설치된 타사 소유 재고만 납품으로 바꿉니다");
                }
            } else if (!location.internal()) {
                throw BusinessException.invalidField(field, "NOT_INTERNAL", "자사 창고 위치에서만 출고할 수 있습니다");
            }
        }
        ledger.checkCounting(keys, canCorrectRecords);
        // 소진 이력이 출고 묶음을 가리키도록 묶음을 먼저 저장한다(출고 취소가 이 묶음으로 소진을 되돌린다).
        StockTransaction transaction = ledger.start(
                TransactionType.ISSUE,
                date,
                requestId,
                issue.note(),
                t -> t.from(issue.sourceType(), issue.sourceId(), issue.customerPartnerId(), issue.referenceNo()),
                actorId);
        allocations.ifAvailable(a -> a.consumeForIssue(
                issue.projectId(),
                lines.stream()
                        .map(line -> new IssuedStock(
                                new OwnedProduct(line.productId(), line.ownerType(), line.ownerPartnerId()),
                                line.quantity(),
                                line.equipmentIds()))
                        .toList(),
                transaction.id(),
                actorId));
        StockPosting posting = new StockPosting();
        for (int i = 0; i < lines.size(); i++) {
            posting.add(keys.get(i), -lines.get(i).quantity());
        }
        ledger.apply(posting, date, true);
        List<EquipmentAt> expected = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            StockKey key = keys.get(i);
            for (UUID equipmentId : lines.get(i).equipmentIds()) {
                expected.add(new EquipmentAt(
                        equipmentId,
                        key.productId(),
                        key.locationId(),
                        key.condition(),
                        key.ownerType(),
                        key.ownerPartnerId()));
            }
        }
        if (!expected.isEmpty()) {
            equipments.lockAt(expected, date);
        }
        List<ThirdPartyOut> borrowed = lines.stream()
                .filter(line -> line.ownerType() == OwnerType.THIRD_PARTY)
                .map(line -> new ThirdPartyOut(
                        line.productId(), line.ownerPartnerId(), line.quantity(), line.equipmentIds()))
                .toList();
        if (!borrowed.isEmpty()) {
            loans.ifAvailable(l -> l.checkPermanentOut(borrowed));
        }

        List<LedgerEntry> entries = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            IssueLine line = lines.get(i);
            ProductSnapshot product = productById.get(line.productId());
            if (product.serialManaged()) {
                for (UUID equipmentId : line.equipmentIds()) {
                    entries.add(transaction
                            .line(entries.size() + 1, keys.get(i), -1, product, equipmentId, null, null)
                            .forTradeLine(line.tradeLineId()));
                }
            } else {
                entries.add(transaction
                        .line(entries.size() + 1, keys.get(i), -line.quantity(), product, null, null, null)
                        .forTradeLine(line.tradeLineId()));
            }
        }
        List<LedgerEntry> saved = ledger.write(entries);
        List<DeliveryEvent> events = saved.stream()
                .filter(entry -> entry.equipmentId() != null)
                .map(entry -> new DeliveryEvent(
                        entry.equipmentId(),
                        TransactionType.ISSUE.name(),
                        date,
                        issue.projectId(),
                        issue.customerPartnerId(),
                        entry.id(),
                        issue.note()))
                .toList();
        if (!events.isEmpty()) {
            equipments.recordDelivery(events, actorId);
        }
        return transaction.id();
    }

    /** 시리얼 제품은 수량만큼 장비를 고른다(INV-23). 한 요청에서 같은 장비를 두 번 고를 수 없다. 시리얼 제품이 아니면 장비를 고르지 않는다. */
    private static void checkEquipmentCount(ProductSnapshot product, IssueLine line, int index, Set<UUID> seen) {
        String field = "lines[" + index + "].equipmentIds";
        if (!product.serialManaged()) {
            if (!line.equipmentIds().isEmpty()) {
                throw BusinessException.invalidField(field, "NOT_SERIAL_MANAGED", "시리얼 관리 제품이 아닙니다");
            }
            return;
        }
        if (line.equipmentIds().size() != line.quantity()) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("line", index);
            details.put("quantity", line.quantity());
            details.put("serialCount", line.equipmentIds().size());
            throw new BusinessException(ErrorCode.SERIAL_COUNT_MISMATCH, null, "INV-23", details);
        }
        for (UUID equipmentId : line.equipmentIds()) {
            if (!seen.add(equipmentId)) {
                throw BusinessException.invalidField(field, "DUPLICATE", "같은 장비를 두 번 골랐습니다");
            }
        }
    }
}
