package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.InventoryCommands;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.Receipt;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.ReceiptLine;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.PurchaseReferences;
import kr.co.unipoint.asset.inventory.api.SerialEquipments;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.LedgerEvent;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.NewEquipment;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.SupplierExchange;
import kr.co.unipoint.asset.inventory.api.StockAllocations.ReceivedStock;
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
import org.springframework.stereotype.Component;

/**
 * 들여오는 처리: 발주 입고({@link InventoryCommands#receive})와 발주 외 입고({@link UnplannedReceiptService}). 둘 다 자사 창고 위치에 자사 재고로
 * 넣는다. 검사 순서와 오류는 {@link InventoryCommands#receive}를 본다.
 */
@Component
class InventoryReceipts {

    private final StockLedger ledger;
    private final ProductLookup products;
    private final LocationLookup locations;
    private final SerialEquipments equipments;
    private final CorrectionEquipment correctionEquipment;

    InventoryReceipts(
            StockLedger ledger,
            ProductLookup products,
            LocationLookup locations,
            SerialEquipments equipments,
            CorrectionEquipment correctionEquipment) {
        this.ledger = ledger;
        this.products = products;
        this.locations = locations;
        this.equipments = equipments;
        this.correctionEquipment = correctionEquipment;
    }

    UUID receive(Receipt receipt, String requestId, boolean canCorrectRecords, UUID actorId) {
        return post(TransactionType.RECEIPT, receipt, t -> {}, requestId, canCorrectRecords, actorId);
    }

    /**
     * @param type {@code RECEIPT} 또는 {@code UNPLANNED_RECEIPT}
     * @param extra 처리 묶음을 저장하기 전에 더 적을 것(사유 등)
     */
    UUID post(
            TransactionType type,
            Receipt receipt,
            Consumer<StockTransaction> extra,
            String requestId,
            boolean canCorrectRecords,
            UUID actorId) {
        LocalDate date = receipt.businessDate();
        ledger.checkDate(date, canCorrectRecords);
        List<ReceiptLine> lines = receipt.lines();
        Map<UUID, ProductSnapshot> productById = products.lockForStock(
                lines.stream().map(ReceiptLine::productId).distinct().toList());
        for (int i = 0; i < lines.size(); i++) {
            ReceiptLine line = lines.get(i);
            ProductSnapshot product = productById.get(line.productId());
            if (product == null) {
                throw BusinessException.invalidField("lines[" + i + "].productId", "NOT_FOUND", "없는 제품입니다");
            }
            if (!product.active()) {
                throw new BusinessException(
                        ErrorCode.PRODUCT_INACTIVE, null, "INV-70", Map.of("productId", product.id()));
            }
            checkSerials(product, line, i);
            checkReplaces(type, receipt, line, i);
        }
        Map<UUID, LocationSnapshot> locationById = locations.lockForStock(
                lines.stream().map(ReceiptLine::locationId).distinct().toList());
        List<StockKey> keys = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            ReceiptLine line = lines.get(i);
            checkLocation(locationById.get(line.locationId()), line.stockCondition(), i);
            keys.add(
                    StockKey.of(line.productId(), line.locationId(), line.stockCondition(), OwnerType.OWN, null, null));
        }
        ledger.checkCounting(keys, canCorrectRecords);
        StockPosting posting = new StockPosting();
        for (int i = 0; i < lines.size(); i++) {
            posting.add(keys.get(i), lines.get(i).quantity());
        }
        ledger.apply(posting, date);

        // 장비 → 원장 줄 → 장비 이력 순서로 저장한다(원장 줄이 장비를, 이력이 원장 줄을 가리킨다)
        StockTransaction transaction = ledger.start(
                type,
                date,
                requestId,
                receipt.note(),
                t -> {
                    t.from(
                            receipt.sourceType(),
                            receipt.sourceId(),
                            receipt.counterpartyPartnerId(),
                            receipt.referenceNo());
                    extra.accept(t);
                },
                actorId);
        if (type == TransactionType.RECEIPT) {
            ledger.convertReceipt(
                    transaction.id(),
                    lines.stream()
                            .filter(line -> line.tradeLineId() != null)
                            .map(line -> new ReceivedStock(
                                    line.tradeLineId(), line.productId(), line.stockCondition(), line.quantity()))
                            .toList(),
                    actorId);
        }
        List<NewEquipment> newEquipment = new ArrayList<>();
        for (ReceiptLine line : lines) {
            for (String serialNo : line.serialNos()) {
                newEquipment.add(new NewEquipment(
                        line.productId(),
                        blankToNull(serialNo),
                        line.locationId(),
                        line.stockCondition(),
                        OwnerType.OWN,
                        null,
                        date));
            }
        }
        List<UUID> equipmentIds =
                newEquipment.isEmpty() ? List.of() : correctionEquipment.create(newEquipment, actorId);
        List<LedgerEntry> entries = new ArrayList<>();
        int next = 0;
        for (int i = 0; i < lines.size(); i++) {
            ReceiptLine line = lines.get(i);
            ProductSnapshot product = productById.get(line.productId());
            if (product.serialManaged()) {
                for (int s = 0; s < line.serialNos().size(); s++) {
                    entries.add(transaction
                            .line(entries.size() + 1, keys.get(i), 1, product, equipmentIds.get(next++), null, null)
                            .forTradeLine(line.tradeLineId()));
                }
            } else {
                entries.add(transaction
                        .line(entries.size() + 1, keys.get(i), line.quantity(), product, null, null, null)
                        .forTradeLine(line.tradeLineId()));
            }
        }
        List<LedgerEntry> saved = ledger.write(entries);
        List<LedgerEvent> events = saved.stream()
                .filter(entry -> entry.equipmentId() != null)
                .map(entry -> new LedgerEvent(
                        entry.equipmentId(),
                        type.name(),
                        date,
                        entry.locationId(),
                        entry.stockCondition(),
                        entry.id(),
                        null))
                .toList();
        if (!events.isEmpty()) {
            equipments.recordLedger(events, actorId);
        }
        List<SupplierExchange> exchanges = new ArrayList<>();
        int created = 0;
        for (ReceiptLine line : lines) {
            for (int s = 0; s < line.serialNos().size(); s++, created++) {
                UUID replaces = line.replacesEquipmentIds().isEmpty()
                        ? null
                        : line.replacesEquipmentIds().get(s);
                if (replaces != null) {
                    exchanges.add(new SupplierExchange(replaces, equipmentIds.get(created)));
                }
            }
        }
        if (!exchanges.isEmpty()) {
            equipments.linkSupplierExchange(receipt.sourceId(), exchanges, actorId);
        }
        return transaction.id();
    }

    /** 대신 받는 장비는 발주 입고의 시리얼마다 하나까지 넣는다(EQ11). */
    private static void checkReplaces(TransactionType type, Receipt receipt, ReceiptLine line, int index) {
        if (line.replacesEquipmentIds().stream().allMatch(Objects::isNull)) {
            return;
        }
        String field = "lines[" + index + "].serials";
        if (type != TransactionType.RECEIPT || !PurchaseReferences.SOURCE_TRADE_DOCUMENT.equals(receipt.sourceType())) {
            throw BusinessException.invalidField(field, "NOT_ALLOWED", "대신 받는 장비는 발주 입고에서만 넣습니다");
        }
        if (line.replacesEquipmentIds().size() != line.serialNos().size()) {
            throw BusinessException.invalidField(field, "SIZE", "대신 받는 장비는 시리얼마다 하나까지 넣습니다");
        }
    }

    /** 시리얼 제품은 수량만큼 시리얼(미확인 포함)을 넣는다(INV-23). 시리얼 제품이 아니면 시리얼을 넣지 않는다. */
    private static void checkSerials(ProductSnapshot product, ReceiptLine line, int index) {
        if (product.serialManaged()) {
            if (line.serialNos().size() != line.quantity()) {
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("line", index);
                details.put("quantity", line.quantity());
                details.put("serialCount", line.serialNos().size());
                throw new BusinessException(ErrorCode.SERIAL_COUNT_MISMATCH, null, "INV-23", details);
            }
        } else if (!line.serialNos().isEmpty()) {
            throw BusinessException.invalidField(
                    "lines[" + index + "].serials", "NOT_SERIAL_MANAGED", "시리얼 관리 제품이 아닙니다");
        }
    }

    /** 자사 창고 위치에만 넣는다. 수리 중 상태로는 넣지 않는다. */
    private static void checkLocation(LocationSnapshot location, StockCondition condition, int index) {
        String field = "lines[" + index + "].locationId";
        if (location == null) {
            throw BusinessException.invalidField(field, "NOT_FOUND", "없는 위치입니다");
        }
        if (!location.internal()) {
            throw BusinessException.invalidField(field, "NOT_INTERNAL", "자사 창고 위치에만 입고할 수 있습니다");
        }
        if (!location.active()) {
            throw new BusinessException(ErrorCode.LOCATION_INACTIVE, null, null, Map.of("locationId", location.id()));
        }
        if (condition == StockCondition.IN_REPAIR) {
            throw BusinessException.invalidField(
                    "lines[" + index + "].stockCondition", "NOT_ALLOWED", "정상·검수 대기·불량 상태로만 입고합니다");
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
