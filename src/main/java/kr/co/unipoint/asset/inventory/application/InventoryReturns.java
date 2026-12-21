package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.InventoryCommands;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.CustomerReturn;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.Exchange;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.ExchangeItem;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.ReturnLine;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.SupplierReturn;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.SupplierReturnLine;
import kr.co.unipoint.asset.inventory.api.LoanStock;
import kr.co.unipoint.asset.inventory.api.LoanStock.ThirdPartyOut;
import kr.co.unipoint.asset.inventory.api.OwnedProduct;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.SerialEquipments;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.Delivered;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.DeliveryEvent;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.EndEvent;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.EquipmentAt;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.Exchanged;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.LedgerEvent;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.Place;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.Stocked;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.domain.InventoryRecords;
import kr.co.unipoint.asset.inventory.domain.LedgerEntry;
import kr.co.unipoint.asset.inventory.domain.StockKey;
import kr.co.unipoint.asset.inventory.domain.StockPosting;
import kr.co.unipoint.asset.inventory.domain.StockTransaction;
import kr.co.unipoint.asset.inventory.domain.StockTransactionRepository;
import kr.co.unipoint.asset.inventory.domain.TransactionType;
import kr.co.unipoint.asset.product.api.ProductLookup;
import kr.co.unipoint.asset.product.api.ProductSnapshot;
import kr.co.unipoint.asset.warehouse.api.LocationLookup;
import kr.co.unipoint.asset.warehouse.api.LocationSnapshot;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * 고객 반품 받기·교체해 주기·공급사에 반품({@link InventoryCommands#customerReturn}·{@link InventoryCommands#exchange}·{@link
 * InventoryCommands#supplierReturn}, 재고 원장 처리 규칙 5.1·5.3·5.5). 검사 순서와 오류는 인터페이스를 본다. 납품·매출·매입 문서 쪽은 부르는 모듈(delivery)이
 * 맡고, 여기서는 원장과 장비만 다룬다.
 */
@Component
class InventoryReturns {

    static final String SOURCE_PROJECT = "PROJECT";
    static final String SOURCE_TRADE_DOCUMENT = "TRADE_DOCUMENT";
    static final String SOURCE_STOCK_TRANSACTION = "STOCK_TRANSACTION";

    private final StockLedger ledger;
    private final ProductLookup products;
    private final LocationLookup locations;
    private final SerialEquipments equipments;
    private final InventoryRecords records;
    private final StockTransactionRepository transactions;
    private final ObjectProvider<LoanStock> loans;

    InventoryReturns(
            StockLedger ledger,
            ProductLookup products,
            LocationLookup locations,
            SerialEquipments equipments,
            InventoryRecords records,
            StockTransactionRepository transactions,
            ObjectProvider<LoanStock> loans) {
        this.ledger = ledger;
        this.products = products;
        this.locations = locations;
        this.equipments = equipments;
        this.records = records;
        this.transactions = transactions;
        this.loans = loans;
    }

    UUID customerReturn(CustomerReturn request, String requestId, boolean canCorrectRecords, UUID actorId) {
        LocalDate date = request.businessDate();
        ledger.checkDate(date, canCorrectRecords);
        List<ReturnLine> lines = request.lines();
        Map<UUID, ProductSnapshot> productById = products.lockForStock(
                lines.stream().map(ReturnLine::productId).distinct().toList());
        Set<UUID> seen = new HashSet<>();
        for (ReturnLine line : lines) {
            ProductSnapshot product = productById.get(line.productId());
            if (product == null) {
                throw BusinessException.invalidField(line.field() + ".productId", "NOT_FOUND", "없는 제품입니다");
            }
            if (product.serialManaged() != (line.equipmentId() != null)) {
                throw BusinessException.invalidField(line.field(), "SERIAL_RULE", "시리얼 관리 제품은 장비를, 아니면 수량을 고릅니다");
            }
            if (line.equipmentId() != null && !seen.add(line.equipmentId())) {
                throw BusinessException.invalidField(line.field() + ".equipmentId", "DUPLICATE", "같은 장비를 두 번 골랐습니다");
            }
        }
        LocationSnapshot location = receiveLocation(request.locationId(), "locationId");
        List<UUID> equipmentIds = lines.stream()
                .map(ReturnLine::equipmentId)
                .filter(Objects::nonNull)
                .toList();
        Map<UUID, Delivered> delivered =
                equipmentIds.isEmpty() ? Map.of() : equipments.lockDelivered(equipmentIds, date);
        List<UUID> mismatched = new ArrayList<>();
        List<StockKey> keys = new ArrayList<>();
        for (ReturnLine line : lines) {
            OwnedProduct owner;
            if (line.equipmentId() != null) {
                Delivered d = delivered.get(line.equipmentId());
                if (!d.productId().equals(line.productId())
                        || !Objects.equals(d.projectId(), request.projectId())
                        || !Objects.equals(d.customerId(), request.customerId())) {
                    mismatched.add(line.equipmentId());
                }
                owner = new OwnedProduct(line.productId(), d.ownerType(), d.ownerPartnerId());
            } else {
                owner = issuedOwner(line);
            }
            keys.add(StockKey.of(
                    line.productId(),
                    location.id(),
                    StockCondition.INSPECTION,
                    owner.ownerType(),
                    owner.ownerPartnerId(),
                    line.field()));
        }
        if (!mismatched.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.EQUIPMENT_STATE_INVALID, null, "INV-21", Map.of("equipmentIds", mismatched));
        }
        ledger.checkCounting(keys, canCorrectRecords);
        StockTransaction transaction = ledger.start(
                TransactionType.CUSTOMER_RETURN,
                date,
                requestId,
                request.note(),
                t -> {
                    t.from(SOURCE_PROJECT, request.projectId(), request.customerId(), null);
                    t.because(null, request.reason());
                },
                actorId);
        StockPosting posting = new StockPosting();
        for (int i = 0; i < lines.size(); i++) {
            posting.add(keys.get(i), lines.get(i).quantity());
        }
        ledger.apply(posting, date);
        List<LedgerEntry> entries = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            ReturnLine line = lines.get(i);
            entries.add(transaction
                    .line(
                            entries.size() + 1,
                            keys.get(i),
                            line.quantity(),
                            productById.get(line.productId()),
                            line.equipmentId(),
                            null,
                            null)
                    .forTradeLine(line.tradeLineId()));
        }
        List<LedgerEntry> saved = ledger.write(entries);
        List<LedgerEvent> events = saved.stream()
                .filter(entry -> entry.equipmentId() != null)
                .map(entry -> new LedgerEvent(
                        entry.equipmentId(),
                        TransactionType.CUSTOMER_RETURN.name(),
                        date,
                        entry.locationId(),
                        entry.stockCondition(),
                        entry.id(),
                        request.reason()))
                .toList();
        if (!events.isEmpty()) {
            equipments.recordLedger(events, actorId);
        }
        return transaction.id();
    }

    UUID exchange(Exchange request, String requestId, boolean canCorrectRecords, UUID actorId) {
        LocalDate date = request.businessDate();
        ledger.checkDate(date, canCorrectRecords);
        List<ExchangeItem> items = request.items();
        Set<UUID> seen = new HashSet<>();
        for (int i = 0; i < items.size(); i++) {
            ExchangeItem item = items.get(i);
            if (!seen.add(item.returnedEquipmentId())) {
                throw BusinessException.invalidField(
                        "items[" + i + "].returnedEquipmentId", "DUPLICATE", "같은 장비를 두 번 골랐습니다");
            }
            if (!seen.add(item.replacementEquipmentId())) {
                throw BusinessException.invalidField(
                        "items[" + i + "].replacementEquipmentId", "DUPLICATE", "같은 장비를 두 번 골랐습니다");
            }
            if ((item.warrantyStart() == null) != (item.warrantyEnd() == null)) {
                throw BusinessException.invalidField("items[" + i + "].warranty", "BOTH_DATES", "보증 시작일과 만료일을 함께 넣습니다");
            }
            if (item.warrantyStart() != null && item.warrantyEnd().isBefore(item.warrantyStart())) {
                throw BusinessException.invalidField(
                        "items[" + i + "].warranty.endDate", "BEFORE_START", "보증 만료일이 시작일보다 앞섭니다");
            }
        }
        Map<UUID, Delivered> delivered = equipments.lockDelivered(
                items.stream().map(ExchangeItem::returnedEquipmentId).toList(), date);
        Delivered first = delivered.get(items.getFirst().returnedEquipmentId());
        for (int i = 0; i < items.size(); i++) {
            Delivered d = delivered.get(items.get(i).returnedEquipmentId());
            if (!Objects.equals(d.projectId(), first.projectId())
                    || !Objects.equals(d.customerId(), first.customerId())) {
                throw BusinessException.invalidField(
                        "items[" + i + "].returnedEquipmentId", "MIXED_PROJECT", "한 번에 한 프로젝트·납품처의 장비만 교체합니다");
            }
        }
        Map<UUID, ProductSnapshot> productById = products.lockForStock(
                delivered.values().stream().map(Delivered::productId).distinct().toList());
        Map<UUID, Stocked> replacements = equipments.placesOf(
                items.stream().map(ExchangeItem::replacementEquipmentId).toList());
        List<UUID> notAvailable = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            ExchangeItem item = items.get(i);
            Stocked replacement = replacements.get(item.replacementEquipmentId());
            Place place = replacement == null ? null : replacement.place();
            if (place == null || place.stockCondition() != StockCondition.AVAILABLE) {
                notAvailable.add(item.replacementEquipmentId());
            } else if (!place.productId()
                    .equals(delivered.get(item.returnedEquipmentId()).productId())) {
                throw BusinessException.invalidField(
                        "items[" + i + "].replacementEquipmentId", "OTHER_PRODUCT", "같은 제품의 장비로만 교체합니다");
            }
        }
        if (!notAvailable.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.EQUIPMENT_STATE_INVALID, null, "INV-21", Map.of("equipmentIds", notAvailable));
        }
        Set<UUID> locationIds = new HashSet<>();
        items.forEach(item -> {
            locationIds.add(item.receiveLocationId());
            locationIds.add(
                    replacements.get(item.replacementEquipmentId()).place().locationId());
        });
        Map<UUID, LocationSnapshot> locationById = locations.lockForStock(locationIds);
        List<StockKey> inKeys = new ArrayList<>();
        List<StockKey> outKeys = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            ExchangeItem item = items.get(i);
            String field = "items[" + i + "].receiveLocationId";
            LocationSnapshot receive = locationById.get(item.receiveLocationId());
            checkReceiveLocation(receive, field);
            Delivered d = delivered.get(item.returnedEquipmentId());
            inKeys.add(StockKey.of(
                    d.productId(), receive.id(), StockCondition.INSPECTION, d.ownerType(), d.ownerPartnerId(), field));
            Place place = replacements.get(item.replacementEquipmentId()).place();
            LocationSnapshot from = locationById.get(place.locationId());
            if (from == null || !from.internal()) {
                throw BusinessException.invalidField(
                        "items[" + i + "].replacementEquipmentId", "NOT_INTERNAL", "자사 창고에 있는 장비로만 교체합니다");
            }
            outKeys.add(StockKey.of(
                    place.productId(),
                    place.locationId(),
                    StockCondition.AVAILABLE,
                    place.ownerType(),
                    place.ownerPartnerId(),
                    "items[" + i + "].replacementEquipmentId"));
        }
        List<StockKey> allKeys = new ArrayList<>(inKeys);
        allKeys.addAll(outKeys);
        ledger.checkCounting(allKeys, canCorrectRecords);
        StockTransaction transaction = ledger.start(
                TransactionType.EXCHANGE,
                date,
                requestId,
                request.note(),
                t -> {
                    t.from(SOURCE_PROJECT, first.projectId(), first.customerId(), null);
                    t.because(null, request.reason());
                },
                actorId);
        StockPosting posting = new StockPosting();
        for (int i = 0; i < items.size(); i++) {
            posting.add(inKeys.get(i), 1);
            posting.add(outKeys.get(i), -1);
        }
        ledger.apply(posting, date);
        List<EquipmentAt> expected = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            StockKey key = outKeys.get(i);
            expected.add(new EquipmentAt(
                    items.get(i).replacementEquipmentId(),
                    key.productId(),
                    key.locationId(),
                    key.condition(),
                    key.ownerType(),
                    key.ownerPartnerId()));
        }
        equipments.lockAt(expected, date);
        List<ThirdPartyOut> borrowed = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            StockKey key = outKeys.get(i);
            if (key.ownerType() == OwnerType.THIRD_PARTY) {
                borrowed.add(new ThirdPartyOut(
                        key.productId(),
                        key.ownerPartnerId(),
                        1,
                        List.of(items.get(i).replacementEquipmentId())));
            }
        }
        if (!borrowed.isEmpty()) {
            loans.ifAvailable(l -> l.checkPermanentOut(borrowed));
        }
        List<LedgerEntry> entries = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            ExchangeItem item = items.get(i);
            ProductSnapshot product = productById.get(inKeys.get(i).productId());
            UUID pairId = UUID.randomUUID();
            entries.add(transaction.line(
                    entries.size() + 1, inKeys.get(i), 1, product, item.returnedEquipmentId(), pairId, null));
            entries.add(transaction.line(
                    entries.size() + 1, outKeys.get(i), -1, product, item.replacementEquipmentId(), pairId, null));
        }
        List<LedgerEntry> saved = ledger.write(entries);
        List<LedgerEvent> arrivals = new ArrayList<>();
        List<DeliveryEvent> deliveries = new ArrayList<>();
        for (LedgerEntry entry : saved) {
            if (entry.quantityDelta() > 0) {
                arrivals.add(new LedgerEvent(
                        entry.equipmentId(),
                        TransactionType.EXCHANGE.name(),
                        date,
                        entry.locationId(),
                        entry.stockCondition(),
                        entry.id(),
                        request.reason()));
            } else {
                deliveries.add(new DeliveryEvent(
                        entry.equipmentId(),
                        TransactionType.EXCHANGE.name(),
                        date,
                        first.projectId(),
                        first.customerId(),
                        entry.id(),
                        request.reason()));
            }
        }
        equipments.recordLedger(arrivals, actorId);
        equipments.recordDelivery(deliveries, actorId);
        equipments.recordExchange(
                items.stream()
                        .map(item -> new Exchanged(
                                item.returnedEquipmentId(),
                                item.replacementEquipmentId(),
                                item.warrantyStart(),
                                item.warrantyEnd(),
                                request.reason()))
                        .toList(),
                actorId);
        return transaction.id();
    }

    UUID supplierReturn(SupplierReturn request, String requestId, boolean canCorrectRecords, UUID actorId) {
        LocalDate date = request.businessDate();
        ledger.checkDate(date, canCorrectRecords);
        UUID supplierId = request.supplierId();
        String referenceNo = null;
        boolean unplanned = SOURCE_STOCK_TRANSACTION.equals(request.sourceType());
        if (unplanned) {
            StockTransaction source = transactions
                    .findForUpdate(request.sourceId())
                    .filter(t -> t.transactionType() == TransactionType.UNPLANNED_RECEIPT && t.posted())
                    .orElseThrow(() ->
                            BusinessException.invalidField("unplannedReceiptId", "NOT_FOUND", "발주 없이 입고한 처리가 아닙니다"));
            supplierId = source.counterpartyPartnerId();
            referenceNo = source.transactionNo();
        }
        List<SupplierReturnLine> lines = request.lines();
        List<StockKey> keys = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            SupplierReturnLine line = lines.get(i);
            if (line.stockCondition() == StockCondition.IN_REPAIR) {
                throw BusinessException.invalidField(
                        "lines[" + i + "].stockCondition", "NOT_RETURNABLE", "수리 중 재고는 공급사에 반품하지 않습니다");
            }
            keys.add(StockKey.of(
                    line.productId(),
                    line.locationId(),
                    line.stockCondition(),
                    OwnerType.OWN,
                    null,
                    "lines[" + i + "]"));
        }
        Map<UUID, ProductSnapshot> productById = products.lockForStock(
                lines.stream().map(SupplierReturnLine::productId).distinct().toList());
        Set<UUID> seen = new HashSet<>();
        for (int i = 0; i < lines.size(); i++) {
            SupplierReturnLine line = lines.get(i);
            ProductSnapshot product = productById.get(line.productId());
            if (product == null) {
                throw BusinessException.invalidField("lines[" + i + "].productId", "NOT_FOUND", "없는 제품입니다");
            }
            checkEquipmentCount(product, line, i, seen);
        }
        Map<UUID, LocationSnapshot> locationById = locations.lockForStock(
                lines.stream().map(SupplierReturnLine::locationId).distinct().toList());
        for (int i = 0; i < lines.size(); i++) {
            LocationSnapshot location = locationById.get(lines.get(i).locationId());
            String field = "lines[" + i + "].locationId";
            if (location == null) {
                throw BusinessException.invalidField(field, "NOT_FOUND", "없는 위치입니다");
            }
            if (!location.internal()) {
                throw BusinessException.invalidField(field, "NOT_INTERNAL", "자사 창고 위치에서만 반품합니다");
            }
        }
        ledger.checkCounting(keys, canCorrectRecords);
        checkReturnable(request, unplanned);
        String finalReference = referenceNo;
        UUID finalSupplier = supplierId;
        StockTransaction transaction = ledger.start(
                TransactionType.SUPPLIER_RETURN,
                date,
                requestId,
                request.note(),
                t -> {
                    t.from(request.sourceType(), request.sourceId(), finalSupplier, finalReference);
                    t.because(request.reasonCode(), request.reason());
                },
                actorId);
        StockPosting posting = new StockPosting();
        for (int i = 0; i < lines.size(); i++) {
            posting.add(keys.get(i), -lines.get(i).quantity());
        }
        ledger.apply(posting, date);
        List<EquipmentAt> expected = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            SupplierReturnLine line = lines.get(i);
            StockKey key = keys.get(i);
            for (UUID equipmentId : line.equipmentIds()) {
                expected.add(new EquipmentAt(
                        equipmentId,
                        key.productId(),
                        key.locationId(),
                        key.condition(),
                        key.ownerType(),
                        key.ownerPartnerId()));
            }
            if (!line.equipmentIds().isEmpty()) {
                Set<UUID> received = records.equipmentReceivedBy(
                        line.equipmentIds(), line.tradeLineId(), unplanned ? request.sourceId() : null);
                List<UUID> other = line.equipmentIds().stream()
                        .filter(id -> !received.contains(id))
                        .toList();
                if (!other.isEmpty()) {
                    throw new BusinessException(
                            ErrorCode.EQUIPMENT_STATE_INVALID, null, "INV-21", Map.of("equipmentIds", other));
                }
            }
        }
        if (!expected.isEmpty()) {
            equipments.lockAt(expected, date);
        }
        List<LedgerEntry> entries = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            SupplierReturnLine line = lines.get(i);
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
        List<EndEvent> ended = saved.stream()
                .filter(entry -> entry.equipmentId() != null)
                .map(entry -> new EndEvent(
                        entry.equipmentId(),
                        TransactionType.SUPPLIER_RETURN.name(),
                        date,
                        entry.id(),
                        request.reason()))
                .toList();
        if (!ended.isEmpty()) {
            equipments.recordSupplierReturn(ended, actorId);
        }
        return transaction.id();
    }

    /** 돌려보낼 수 있는 수량: 그 품목(발주 외 입고면 그 입고의 제품)으로 들어와 남은 수량을 넘지 않는다. */
    private void checkReturnable(SupplierReturn request, boolean unplanned) {
        Map<UUID, Integer> requested = new LinkedHashMap<>();
        for (SupplierReturnLine line : request.lines()) {
            requested.merge(unplanned ? line.productId() : line.tradeLineId(), line.quantity(), Integer::sum);
        }
        Map<UUID, Integer> returnable = unplanned
                ? records.returnableFromUnplanned(request.sourceId(), requested.keySet())
                : records.receivedByTradeLine(requested.keySet());
        for (Map.Entry<UUID, Integer> e : requested.entrySet()) {
            int limit = returnable.getOrDefault(e.getKey(), 0);
            if (e.getValue() > limit) {
                Map<String, Object> details = new HashMap<>();
                details.put(unplanned ? "productId" : "tradeLineId", e.getKey());
                details.put("returnable", limit);
                details.put("requested", e.getValue());
                throw new BusinessException(ErrorCode.RETURN_EXCEEDS_DELIVERED, null, null, details);
            }
        }
    }

    /** 수량 제품 반품의 소유: 그 출고 줄의 소유. 직납(출고 없음)이면 자사. */
    private OwnedProduct issuedOwner(ReturnLine line) {
        if (line.issueTransactionId() == null) {
            return new OwnedProduct(line.productId(), OwnerType.OWN, null);
        }
        List<OwnedProduct> owners = records.issuedOwners(line.issueTransactionId(), line.productId());
        if (owners.size() > 1) {
            throw BusinessException.invalidField(
                    line.field(), "MIXED_OWNERS", "소유가 다른 재고를 함께 출고한 품목은 반품 수량을 나눌 수 없습니다");
        }
        return owners.isEmpty() ? new OwnedProduct(line.productId(), OwnerType.OWN, null) : owners.getFirst();
    }

    private LocationSnapshot receiveLocation(UUID locationId, String field) {
        LocationSnapshot location = locations.lockForStock(List.of(locationId)).get(locationId);
        checkReceiveLocation(location, field);
        return location;
    }

    private static void checkReceiveLocation(LocationSnapshot location, String field) {
        if (location == null) {
            throw BusinessException.invalidField(field, "NOT_FOUND", "없는 위치입니다");
        }
        if (!location.internal()) {
            throw BusinessException.invalidField(field, "NOT_INTERNAL", "자사 창고 위치에만 받을 수 있습니다");
        }
        if (!location.active()) {
            throw new BusinessException(ErrorCode.LOCATION_INACTIVE, null, null, Map.of("locationId", location.id()));
        }
    }

    /** 시리얼 제품은 수량만큼 장비를 고른다(INV-23). 한 요청에서 같은 장비를 두 번 고를 수 없다. */
    private static void checkEquipmentCount(
            ProductSnapshot product, SupplierReturnLine line, int index, Set<UUID> seen) {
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
