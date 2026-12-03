package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.SerialEquipments;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.EquipmentAt;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.LedgerEvent;
import kr.co.unipoint.asset.inventory.application.TransferCommand.Line;
import kr.co.unipoint.asset.inventory.domain.LedgerEntry;
import kr.co.unipoint.asset.inventory.domain.StockKey;
import kr.co.unipoint.asset.inventory.domain.StockPosting;
import kr.co.unipoint.asset.inventory.domain.StockTransaction;
import kr.co.unipoint.asset.inventory.domain.TransactionType;
import kr.co.unipoint.asset.product.api.ProductLookup;
import kr.co.unipoint.asset.product.api.ProductSnapshot;
import kr.co.unipoint.asset.warehouse.api.LocationLookup;
import kr.co.unipoint.asset.warehouse.api.LocationSnapshot;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 위치 옮기기 (API 목록 "위치 옮기기", INV-03·14·48). 유형 TRANSFER. 줄마다 나가는 줄과 들어오는 줄을 짝(pairId)으로 만들고 상태·소유는 바꾸지 않는다. 시리얼
 * 제품은 장비마다 짝을 만든다.
 *
 * <p>자사 창고 위치끼리만 옮긴다. 수리처·대여처·고객사 현장으로 가는 것은 수리 출고·대여 출고·납품 같은 따로 정한 처리다.
 */
@Service
public class TransferService {

    private final StockLedger ledger;
    private final ProductLookup products;
    private final LocationLookup locations;
    private final SerialEquipments equipments;

    TransferService(StockLedger ledger, ProductLookup products, LocationLookup locations, SerialEquipments equipments) {
        this.ledger = ledger;
        this.products = products;
        this.locations = locations;
        this.equipments = equipments;
    }

    /**
     * 검사 순서: 업무 날짜 → 줄(같은 위치·소유 칸 400) → 제품(없음 400) → 시리얼 장비 수({@code SERIAL_COUNT_MISMATCH}) → 위치(없음·자사 창고 아님 400, 사용
     * 중지된 도착 위치 {@code LOCATION_INACTIVE}) → 실사 잠금 → 현재 재고({@code STOCK_INSUFFICIENT}·{@code STOCK_NEGATIVE_ON_PAST_DATE}) →
     * 장비({@code EQUIPMENT_STATE_INVALID}·{@code EQUIPMENT_DATE_ORDER}).
     *
     * @param canCorrectRecords {@code RECORD_CORRECT}가 있으면 7일보다 지난 날짜와 실사 중 범위도 된다
     * @return 만든 처리 묶음 id
     */
    @Transactional
    public UUID transfer(TransferCommand command, String requestId, boolean canCorrectRecords, UUID actorId) {
        LocalDate date = command.businessDate();
        ledger.checkDate(date, canCorrectRecords);
        List<Line> lines = command.lines();
        List<StockKey> fromKeys = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            if (line.fromLocationId().equals(line.toLocationId())) {
                throw BusinessException.invalidField(
                        "lines[" + i + "].toLocationId", "SAME_LOCATION", "출발 위치와 도착 위치가 같습니다");
            }
            fromKeys.add(StockKey.of(
                    line.productId(),
                    line.fromLocationId(),
                    line.stockCondition(),
                    line.ownerType(),
                    line.ownerPartnerId(),
                    "lines[" + i + "].ownerPartnerId"));
        }
        Map<UUID, ProductSnapshot> productById = products.lockForStock(
                lines.stream().map(Line::productId).distinct().toList());
        Set<UUID> seenEquipment = new HashSet<>();
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            ProductSnapshot product = productById.get(line.productId());
            if (product == null) {
                throw BusinessException.invalidField("lines[" + i + "].productId", "NOT_FOUND", "없는 제품입니다");
            }
            checkEquipmentCount(product, line, i, seenEquipment);
        }
        Map<UUID, LocationSnapshot> locationById = locations.lockForStock(lines.stream()
                .flatMap(l -> Stream.of(l.fromLocationId(), l.toLocationId()))
                .distinct()
                .toList());
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            checkInternal(locationById.get(line.fromLocationId()), "lines[" + i + "].fromLocationId");
            LocationSnapshot to = locationById.get(line.toLocationId());
            checkInternal(to, "lines[" + i + "].toLocationId");
            if (!to.active()) {
                throw new BusinessException(ErrorCode.LOCATION_INACTIVE, null, null, Map.of("locationId", to.id()));
            }
        }
        List<StockKey> toKeys = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            toKeys.add(fromKeys.get(i).atLocation(lines.get(i).toLocationId()));
        }
        ledger.checkCounting(Stream.concat(fromKeys.stream(), toKeys.stream()).toList(), canCorrectRecords);
        StockPosting posting = new StockPosting();
        for (int i = 0; i < lines.size(); i++) {
            posting.add(fromKeys.get(i), -lines.get(i).quantity());
            posting.add(toKeys.get(i), lines.get(i).quantity());
        }
        ledger.apply(posting, date);
        List<EquipmentAt> expected = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            StockKey from = fromKeys.get(i);
            for (UUID equipmentId : lines.get(i).equipmentIds()) {
                expected.add(new EquipmentAt(
                        equipmentId,
                        from.productId(),
                        from.locationId(),
                        from.condition(),
                        from.ownerType(),
                        from.ownerPartnerId()));
            }
        }
        if (!expected.isEmpty()) {
            equipments.lockAt(expected, date);
        }

        StockTransaction transaction = ledger.start(TransactionType.TRANSFER, date, requestId, command.note(), actorId);
        List<LedgerEntry> entries = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            ProductSnapshot product = productById.get(line.productId());
            if (product.serialManaged()) {
                for (UUID equipmentId : line.equipmentIds()) {
                    addPair(transaction, entries, fromKeys.get(i), toKeys.get(i), 1, product, equipmentId);
                }
            } else {
                addPair(transaction, entries, fromKeys.get(i), toKeys.get(i), line.quantity(), product, null);
            }
        }
        List<LedgerEntry> saved = ledger.write(entries);
        List<LedgerEvent> events = saved.stream()
                .filter(entry -> entry.equipmentId() != null && entry.quantityDelta() > 0)
                .map(entry -> new LedgerEvent(
                        entry.equipmentId(),
                        TransactionType.TRANSFER.name(),
                        date,
                        entry.locationId(),
                        entry.stockCondition(),
                        entry.id(),
                        command.note()))
                .toList();
        if (!events.isEmpty()) {
            equipments.recordLedger(events, actorId);
        }
        return transaction.id();
    }

    /** 나가는 줄과 들어오는 줄을 같은 pairId로 넣는다. */
    private static void addPair(
            StockTransaction transaction,
            List<LedgerEntry> entries,
            StockKey from,
            StockKey to,
            int quantity,
            ProductSnapshot product,
            UUID equipmentId) {
        UUID pairId = UUID.randomUUID();
        entries.add(transaction.line(entries.size() + 1, from, -quantity, product, equipmentId, pairId, null));
        entries.add(transaction.line(entries.size() + 1, to, quantity, product, equipmentId, pairId, null));
    }

    /** 시리얼 제품은 수량만큼 장비를 고른다. 한 요청에서 같은 장비를 두 번 고를 수 없다. 시리얼 제품이 아니면 장비를 고르지 않는다. */
    private static void checkEquipmentCount(ProductSnapshot product, Line line, int index, Set<UUID> seen) {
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

    private static void checkInternal(LocationSnapshot location, String field) {
        if (location == null) {
            throw BusinessException.invalidField(field, "NOT_FOUND", "없는 위치입니다");
        }
        if (!location.internal()) {
            throw BusinessException.invalidField(field, "NOT_INTERNAL", "자사 창고 위치끼리만 옮길 수 있습니다");
        }
    }
}
