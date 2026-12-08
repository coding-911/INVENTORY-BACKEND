package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.SerialEquipments;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.EquipmentAt;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.LedgerEvent;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.application.InspectionCommand.Line;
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
 * 검수 판정 (API 목록 "검수 판정", 재고 원장 처리 규칙 5.2, #68). 유형 INSPECTION_RESULT. 같은 위치·소유 안에서 상태만 바꾸고, 줄마다 빠지는 줄과 들어오는
 * 줄을 짝(pairId)으로 만든다. 시리얼 제품은 장비마다 짝을 만든다.
 * 정상 판정 수량만큼 검수 대기 배정을 보유 배정으로 전환하고(#88 ③), 검수 대기 재고가 검수 대기 배정보다 적어지면 원장 줄을 쓸 때 자동으로 푼다(INV-81).
 */
@Service
public class InspectionService {

    private final StockLedger ledger;
    private final ProductLookup products;
    private final LocationLookup locations;
    private final SerialEquipments equipments;

    InspectionService(
            StockLedger ledger, ProductLookup products, LocationLookup locations, SerialEquipments equipments) {
        this.ledger = ledger;
        this.products = products;
        this.locations = locations;
        this.equipments = equipments;
    }

    /**
     * 검사 순서: 업무 날짜 → 판정 방향({@code INSPECTION_NOT_ALLOWED}, 정상 → 불량의 사유 400) → 제품(없음 400) → 시리얼 장비 수({@code
     * SERIAL_COUNT_MISMATCH}) → 위치(없음·자사 창고 아님 400) → 실사 잠금 → 현재 재고({@code STOCK_INSUFFICIENT}·{@code
     * STOCK_NEGATIVE_ON_PAST_DATE}) → 장비({@code EQUIPMENT_STATE_INVALID}·{@code EQUIPMENT_DATE_ORDER}).
     *
     * @param canCorrectRecords {@code RECORD_CORRECT}가 있으면 7일보다 지난 날짜와 실사 중 범위도 된다
     * @return 만든 처리 묶음 id
     */
    @Transactional
    public UUID judge(InspectionCommand command, String requestId, boolean canCorrectRecords, UUID actorId) {
        LocalDate date = command.businessDate();
        ledger.checkDate(date, canCorrectRecords);
        List<Line> lines = command.lines();
        List<StockKey> fromKeys = new ArrayList<>();
        List<StockKey> toKeys = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            checkDirection(line, i);
            StockKey from = StockKey.of(
                    line.productId(),
                    line.locationId(),
                    line.fromCondition(),
                    line.ownerType(),
                    line.ownerPartnerId(),
                    "lines[" + i + "].ownerPartnerId");
            fromKeys.add(from);
            toKeys.add(StockKey.of(
                    line.productId(),
                    line.locationId(),
                    line.toCondition(),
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
        Map<UUID, LocationSnapshot> locationById = locations.lockForStock(
                lines.stream().map(Line::locationId).distinct().toList());
        for (int i = 0; i < lines.size(); i++) {
            LocationSnapshot location = locationById.get(lines.get(i).locationId());
            String field = "lines[" + i + "].locationId";
            if (location == null) {
                throw BusinessException.invalidField(field, "NOT_FOUND", "없는 위치입니다");
            }
            if (!location.internal()) {
                throw BusinessException.invalidField(field, "NOT_INTERNAL", "자사 창고 위치의 재고만 판정합니다");
            }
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

        StockTransaction transaction =
                ledger.start(TransactionType.INSPECTION_RESULT, date, requestId, command.note(), actorId);
        Map<UUID, Integer> normal = new HashMap<>();
        for (Line line : lines) {
            if (line.fromCondition() == StockCondition.INSPECTION
                    && line.toCondition() == StockCondition.AVAILABLE
                    && line.ownerType() == OwnerType.OWN) {
                normal.merge(line.productId(), line.quantity(), Integer::sum);
            }
        }
        ledger.convertInspected(transaction.id(), normal, actorId);
        List<LedgerEntry> entries = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            ProductSnapshot product = productById.get(line.productId());
            if (product.serialManaged()) {
                for (UUID equipmentId : line.equipmentIds()) {
                    addPair(
                            transaction,
                            entries,
                            fromKeys.get(i),
                            toKeys.get(i),
                            1,
                            product,
                            equipmentId,
                            line.reason());
                }
            } else {
                addPair(
                        transaction,
                        entries,
                        fromKeys.get(i),
                        toKeys.get(i),
                        line.quantity(),
                        product,
                        null,
                        line.reason());
            }
        }
        List<LedgerEntry> saved = ledger.write(entries);
        List<LedgerEvent> events = saved.stream()
                .filter(entry -> entry.equipmentId() != null && entry.quantityDelta() > 0)
                .map(entry -> new LedgerEvent(
                        entry.equipmentId(),
                        TransactionType.INSPECTION_RESULT.name(),
                        date,
                        entry.locationId(),
                        entry.stockCondition(),
                        entry.id(),
                        entry.note()))
                .toList();
        if (!events.isEmpty()) {
            equipments.recordLedger(events, actorId);
        }
        return transaction.id();
    }

    /** 검수 대기 → 정상·불량, 정상 → 불량만 된다(5.2, #68). 정상 → 불량은 사유가 필수다. */
    private static void checkDirection(Line line, int index) {
        StockCondition from = line.fromCondition();
        StockCondition to = line.toCondition();
        boolean allowed = (from == StockCondition.INSPECTION
                        && (to == StockCondition.AVAILABLE || to == StockCondition.DEFECTIVE))
                || (from == StockCondition.AVAILABLE && to == StockCondition.DEFECTIVE);
        if (!allowed) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("line", index);
            details.put("fromCondition", from);
            details.put("toCondition", to);
            throw new BusinessException(ErrorCode.INSPECTION_NOT_ALLOWED, null, null, details);
        }
        if (from == StockCondition.AVAILABLE
                && (line.reason() == null || line.reason().isBlank())) {
            throw BusinessException.invalidField(
                    "lines[" + index + "].reason", "REQUIRED", "정상 재고를 불량으로 판정할 때는 사유가 필요합니다");
        }
    }

    /** 나가는 줄과 들어오는 줄을 같은 pairId로 넣는다. 사유는 줄 메모로 남긴다. */
    private static void addPair(
            StockTransaction transaction,
            List<LedgerEntry> entries,
            StockKey from,
            StockKey to,
            int quantity,
            ProductSnapshot product,
            UUID equipmentId,
            String reason) {
        UUID pairId = UUID.randomUUID();
        entries.add(transaction.line(entries.size() + 1, from, -quantity, product, equipmentId, pairId, reason));
        entries.add(transaction.line(entries.size() + 1, to, quantity, product, equipmentId, pairId, reason));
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
}
