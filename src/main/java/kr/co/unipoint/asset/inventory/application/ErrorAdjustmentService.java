package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.PurchaseAdjustments;
import kr.co.unipoint.asset.inventory.api.PurchaseAdjustments.AdjustedLine;
import kr.co.unipoint.asset.inventory.api.PurchaseReferences;
import kr.co.unipoint.asset.inventory.api.SerialEquipments;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.EquipmentAt;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.LedgerEvent;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.NewEquipment;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.RemovalEvent;
import kr.co.unipoint.asset.inventory.api.StockAllocations.ReceivedStock;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.application.AdjustmentCommand.Line;
import kr.co.unipoint.asset.inventory.domain.ClosingRecords;
import kr.co.unipoint.asset.inventory.domain.LedgerEntry;
import kr.co.unipoint.asset.inventory.domain.LedgerEntryRepository;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 재고 조정 중 오류 조정 (재고 원장 처리 규칙 9.3·#16·#62·#63, INV-46·63·64). 마감된 달의 처리가 틀렸으면 그달은 그대로 두고 열린 달에 {@code
 * ADJUSTMENT}로 바로잡고, 원래 처리를 처리 묶음의 출처({@code STOCK_TRANSACTION})로 잇는다. 실사 조정은 이 API가 아니라 실사 승인에서 만든다.
 *
 * <ul>
 *   <li>시리얼 제품을 줄이면 고른 장비마다 −1. 원래 처리로 들어온 장비면 실제로 들어오지 않은 것이라 입고 취소로, 아니면 분실로 끝낸다
 *   <li>시리얼 제품을 늘리면 새 장비마다 +1(시리얼을 모르면 미확인)
 *   <li>원래 처리가 발주 입고면 줄에 그 발주 품목을 이을 수 있고, 이으면 품목의 처리 수량도 같은 만큼 고친다(#62). 넘는 만큼은 발주 외 입고로 받는다
 *   <li>늘리는 것은 자사 창고·수리처 위치의 자사 재고만(타사·대여처·고객사 현장 재고는 대차 문서와 함께 늘린다)
 * </ul>
 */
@Service
public class ErrorAdjustmentService {

    /** 처리 묶음 출처 유형: 마감된 달의 원래 처리 묶음(#63). */
    static final String SOURCE_STOCK_TRANSACTION = "STOCK_TRANSACTION";

    /** 처리 묶음 사유 코드. */
    static final String REASON_ERROR_CORRECTION = "ERROR_CORRECTION";

    private final StockLedger ledger;
    private final ClosingRecords closings;
    private final StockTransactionRepository transactions;
    private final LedgerEntryRepository entries;
    private final ProductLookup products;
    private final LocationLookup locations;
    private final SerialEquipments equipments;
    private final ObjectProvider<PurchaseAdjustments> purchases;

    ErrorAdjustmentService(
            StockLedger ledger,
            ClosingRecords closings,
            StockTransactionRepository transactions,
            LedgerEntryRepository entries,
            ProductLookup products,
            LocationLookup locations,
            SerialEquipments equipments,
            ObjectProvider<PurchaseAdjustments> purchases) {
        this.ledger = ledger;
        this.closings = closings;
        this.transactions = transactions;
        this.entries = entries;
        this.products = products;
        this.locations = locations;
        this.equipments = equipments;
        this.purchases = purchases;
    }

    /**
     * 검사 순서: 업무 날짜(미래·마감, 7일 제한 없음) → 원래 처리(없음·확정 아님 400, 열린 달 400 {@code NOT_CLOSED}) → 발주 품목(원래 처리에 없음·제품이 다름·자사
     * 아님 400 → 잔량 {@code RECEIPT_EXCEEDS_REMAINING}·처리 수량 400) → 제품(없음 400, 늘리는데 사용 중지 {@code PRODUCT_INACTIVE}) → 위치(없음
     * 400, 늘리는데 사용 중지 {@code LOCATION_INACTIVE}, 위치와 상태가 맞지 않음 400, 늘리는데 자사 창고·수리처가 아니거나 타사 소유 400) → 시리얼 수({@code
     * SERIAL_COUNT_MISMATCH}) → 실사 잠금 → 현재 재고 → 장비({@code EQUIPMENT_STATE_INVALID}·{@code EQUIPMENT_DATE_ORDER}) → 시리얼 겹침.
     * 오류의 필드 이름은 {@code lines[i]}로 요청 줄 순서를 따른다.
     *
     * @param canCorrectRecords {@code RECORD_CORRECT}가 있으면 실사 중 범위에도 조정한다
     * @return 만든 처리 묶음 id
     */
    @Transactional
    public UUID adjust(AdjustmentCommand command, String requestId, boolean canCorrectRecords, UUID actorId) {
        LocalDate date = command.businessDate();
        ledger.checkDate(date, true);
        StockTransaction source = source(command.sourceTransactionId());
        List<LedgerEntry> sourceEntries = entries.findByTransactionIdOrderByLineNo(source.id());
        List<Line> lines = command.lines();
        checkTradeLines(source, sourceEntries, lines, actorId);

        Map<UUID, ProductSnapshot> productById = products.lockForStock(
                lines.stream().map(Line::productId).distinct().toList());
        Map<UUID, LocationSnapshot> locationById = locations.lockForStock(
                lines.stream().map(Line::locationId).distinct().toList());
        List<StockKey> keys = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            ProductSnapshot product = productById.get(line.productId());
            checkProduct(product, line, i);
            checkLocation(locationById.get(line.locationId()), line, i);
            checkSerials(product, line, i);
            keys.add(StockKey.of(
                    line.productId(),
                    line.locationId(),
                    line.stockCondition(),
                    line.ownerType(),
                    line.ownerPartnerId(),
                    "lines[" + i + "].ownerPartnerId"));
        }
        ledger.checkCounting(keys, canCorrectRecords);
        StockPosting posting = new StockPosting();
        for (int i = 0; i < lines.size(); i++) {
            posting.add(keys.get(i), lines.get(i).quantityDelta());
        }
        ledger.apply(posting, date);

        List<EquipmentAt> leaving = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            StockKey key = keys.get(i);
            for (UUID equipmentId : lines.get(i).equipmentIds()) {
                leaving.add(new EquipmentAt(
                        equipmentId,
                        key.productId(),
                        key.locationId(),
                        key.condition(),
                        key.ownerType(),
                        key.ownerPartnerId()));
            }
        }
        if (!leaving.isEmpty()) {
            equipments.lockAt(leaving, date);
        }

        // 장비 → 원장 줄 → 장비 이력 순서로 저장한다(원장 줄이 장비를, 이력이 원장 줄을 가리킨다)
        StockTransaction transaction = ledger.start(
                TransactionType.ADJUSTMENT,
                date,
                requestId,
                command.note(),
                t -> {
                    t.from(SOURCE_STOCK_TRANSACTION, source.id(), null, source.transactionNo());
                    t.because(REASON_ERROR_CORRECTION, command.reason());
                },
                actorId);
        // 발주 품목 처리 수량이 늘어 잔량이 줄었으니 발주 입고처럼 예정 배정을 전환한다(#88 ⑥ 예정 배정 ≤ 발주 잔량)
        ledger.convertReceipt(
                transaction.id(),
                lines.stream()
                        .filter(line -> line.tradeLineId() != null && line.quantityDelta() > 0)
                        .map(line -> new ReceivedStock(
                                line.tradeLineId(), line.productId(), line.stockCondition(), line.quantityDelta()))
                        .toList(),
                actorId);
        List<NewEquipment> newEquipment = new ArrayList<>();
        for (Line line : lines) {
            for (String serialNo : line.serialNos()) {
                newEquipment.add(new NewEquipment(
                        line.productId(),
                        blankToNull(serialNo),
                        line.locationId(),
                        line.stockCondition(),
                        line.ownerType(),
                        line.ownerPartnerId(),
                        date));
            }
        }
        List<UUID> created = newEquipment.isEmpty() ? List.of() : equipments.create(newEquipment, actorId);
        List<LedgerEntry> out = new ArrayList<>();
        int next = 0;
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            ProductSnapshot product = productById.get(line.productId());
            if (!product.serialManaged()) {
                out.add(transaction
                        .line(out.size() + 1, keys.get(i), line.quantityDelta(), product, null, null, null)
                        .forTradeLine(line.tradeLineId()));
            } else if (line.quantityDelta() < 0) {
                for (UUID equipmentId : line.equipmentIds()) {
                    out.add(transaction
                            .line(out.size() + 1, keys.get(i), -1, product, equipmentId, null, null)
                            .forTradeLine(line.tradeLineId()));
                }
            } else {
                for (int s = 0; s < line.serialNos().size(); s++) {
                    out.add(transaction
                            .line(out.size() + 1, keys.get(i), 1, product, created.get(next++), null, null)
                            .forTradeLine(line.tradeLineId()));
                }
            }
        }
        List<LedgerEntry> saved = ledger.write(out);

        Set<UUID> receivedBySource = new HashSet<>();
        for (LedgerEntry entry : sourceEntries) {
            if (entry.equipmentId() != null && entry.quantityDelta() > 0) {
                receivedBySource.add(entry.equipmentId());
            }
        }
        List<RemovalEvent> removed = new ArrayList<>();
        List<LedgerEvent> arrived = new ArrayList<>();
        for (LedgerEntry entry : saved) {
            if (entry.equipmentId() == null) {
                continue;
            }
            if (entry.quantityDelta() < 0) {
                removed.add(new RemovalEvent(
                        entry.equipmentId(),
                        TransactionType.ADJUSTMENT.name(),
                        date,
                        entry.id(),
                        null,
                        receivedBySource.contains(entry.equipmentId())));
            } else {
                arrived.add(new LedgerEvent(
                        entry.equipmentId(),
                        TransactionType.ADJUSTMENT.name(),
                        date,
                        entry.locationId(),
                        entry.stockCondition(),
                        entry.id(),
                        null));
            }
        }
        if (!removed.isEmpty()) {
            equipments.recordRemoval(removed, actorId);
        }
        if (!arrived.isEmpty()) {
            equipments.recordLedger(arrived, actorId);
        }
        return transaction.id();
    }

    /** 마감된 달의 확정된 처리. 그 달 마감 행을 공유 잠금해 조정하는 동안 해제되지 않게 한다. */
    private StockTransaction source(UUID sourceTransactionId) {
        StockTransaction source = transactions
                .findForUpdate(sourceTransactionId)
                .filter(t -> "POSTED".equals(t.status()))
                .orElseThrow(() -> BusinessException.invalidField("sourceTransactionId", "NOT_FOUND", "없는 처리입니다"));
        if (!closings.lockClosed(YearMonth.from(source.businessDate()))) {
            throw BusinessException.invalidField(
                    "sourceTransactionId", "NOT_CLOSED", "마감된 달의 처리만 바로잡습니다. 열린 달의 처리는 취소하거나 정정해 주세요");
        }
        return source;
    }

    /**
     * 줄에 이은 발주 품목은 원래 처리(발주 입고)의 원장 줄에 있는 품목이고 제품이 같으며 자사 재고다(INV-27). 문서를 잠그고 처리 수량을 고친다(INV-64). 현재 재고보다
     * 먼저 잠근다(발주 입고와 같은 순서).
     */
    private void checkTradeLines(
            StockTransaction source, List<LedgerEntry> sourceEntries, List<Line> lines, UUID actorId) {
        Map<UUID, UUID> productByTradeLine = new HashMap<>();
        for (LedgerEntry entry : sourceEntries) {
            if (entry.tradeLineId() != null) {
                productByTradeLine.put(entry.tradeLineId(), entry.key().productId());
            }
        }
        List<AdjustedLine> adjusted = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            if (line.tradeLineId() == null) {
                continue;
            }
            String field = "lines[" + i + "].tradeLineId";
            if (!PurchaseReferences.SOURCE_TRADE_DOCUMENT.equals(source.sourceType())
                    || !productByTradeLine.containsKey(line.tradeLineId())) {
                throw BusinessException.invalidField(field, "NOT_IN_SOURCE", "원래 처리의 발주 품목이 아닙니다");
            }
            if (!productByTradeLine.get(line.tradeLineId()).equals(line.productId())) {
                throw new BusinessException(
                        ErrorCode.TRADE_LINE_MISMATCH,
                        null,
                        "INV-27",
                        Map.of("tradeLineId", line.tradeLineId(), "line", i));
            }
            if (line.ownerType() != OwnerType.OWN) {
                throw BusinessException.invalidField(field, "NOT_OWN", "발주 품목은 자사 재고로만 고칩니다");
            }
            adjusted.add(new AdjustedLine(i, line.tradeLineId(), line.quantityDelta()));
        }
        if (adjusted.isEmpty()) {
            return;
        }
        PurchaseAdjustments adjustments = purchases.getIfAvailable();
        if (adjustments == null) {
            throw new IllegalStateException("발주 품목 처리 수량을 고칠 모듈이 없습니다");
        }
        adjustments.adjust(source.sourceId(), adjusted, actorId);
    }

    private static void checkProduct(ProductSnapshot product, Line line, int index) {
        if (line.quantityDelta() == 0) {
            throw BusinessException.invalidField("lines[" + index + "].quantityDelta", "ZERO", "늘리거나 줄일 수량을 넣어 주세요");
        }
        if (product == null) {
            throw BusinessException.invalidField("lines[" + index + "].productId", "NOT_FOUND", "없는 제품입니다");
        }
        if (line.quantityDelta() > 0 && !product.active()) {
            throw new BusinessException(ErrorCode.PRODUCT_INACTIVE, null, "INV-70", Map.of("productId", product.id()));
        }
    }

    /** 수리처 위치는 수리 중 상태, 다른 위치는 수리 중이 아닌 상태. 늘리는 것은 자사 창고·수리처의 자사 재고만. */
    private static void checkLocation(LocationSnapshot location, Line line, int index) {
        String field = "lines[" + index + "].locationId";
        if (location == null) {
            throw BusinessException.invalidField(field, "NOT_FOUND", "없는 위치입니다");
        }
        boolean repair = LocationSnapshot.REPAIR.equals(location.locationType());
        if (repair != (line.stockCondition() == StockCondition.IN_REPAIR)) {
            throw BusinessException.invalidField(
                    "lines[" + index + "].stockCondition",
                    "LOCATION_CONDITION",
                    "수리처 위치는 수리 중 상태로, 다른 위치는 수리 중이 아닌 상태로 넣습니다");
        }
        if (line.quantityDelta() > 0) {
            if (!location.active()) {
                throw new BusinessException(
                        ErrorCode.LOCATION_INACTIVE, null, null, Map.of("locationId", location.id()));
            }
            if (!location.internal() && !repair) {
                throw BusinessException.invalidField(
                        field, "NOT_ALLOWED", "대여처·고객사 현장 재고는 대차 문서와 함께 늘립니다. 줄이는 조정만 됩니다");
            }
            if (line.ownerType() == OwnerType.THIRD_PARTY) {
                throw BusinessException.invalidField(
                        "lines[" + index + "].ownerType", "NOT_ALLOWED", "타사 소유 재고는 대차 문서와 함께 늘립니다. 줄이는 조정만 됩니다");
            }
        }
    }

    /** 시리얼 제품은 줄이면 장비를, 늘리면 시리얼(미확인 포함)을 수량만큼(INV-23). 시리얼 제품이 아니면 둘 다 비운다. */
    private static void checkSerials(ProductSnapshot product, Line line, int index) {
        int quantity = Math.abs(line.quantityDelta());
        if (product.serialManaged()) {
            boolean decreasing = line.quantityDelta() < 0;
            int given =
                    decreasing ? line.equipmentIds().size() : line.serialNos().size();
            int other =
                    decreasing ? line.serialNos().size() : line.equipmentIds().size();
            if (given != quantity || other != 0) {
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("line", index);
                details.put("quantity", quantity);
                details.put(decreasing ? "equipmentCount" : "serialCount", given);
                throw new BusinessException(ErrorCode.SERIAL_COUNT_MISMATCH, null, "INV-23", details);
            }
            if (decreasing && Set.copyOf(line.equipmentIds()).size() != quantity) {
                throw BusinessException.invalidField(
                        "lines[" + index + "].equipmentIds", "DUPLICATE", "같은 장비를 두 번 골랐습니다");
            }
        } else if (!line.equipmentIds().isEmpty() || !line.serialNos().isEmpty()) {
            throw BusinessException.invalidField(
                    "lines[" + index + "].serials", "NOT_SERIAL_MANAGED", "시리얼 관리 제품이 아닙니다");
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
