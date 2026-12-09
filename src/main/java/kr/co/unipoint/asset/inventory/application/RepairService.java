package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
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
import kr.co.unipoint.asset.inventory.api.SerialEquipments.NewEquipment;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.Replacement;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.application.RepairCommand.InLine;
import kr.co.unipoint.asset.inventory.application.RepairCommand.OutLine;
import kr.co.unipoint.asset.inventory.application.RepairCommand.Returned;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 수리 보내기·받기 (API 목록 "수리 보내기", "수리 받기", 재고 원장 처리 규칙 5.4). 수리는 회사 자산이 그대로인 이동이라 자사 창고 위치와 수리처(외부 위치, 유형
 * REPAIR) 사이에 나가는 줄·들어오는 줄을 짝(pairId)으로 쓴다. 보내면 수리처에 수리 중(IN_REPAIR)으로, 받으면 자사 창고에 검수 대기로 들어온다.
 *
 * <p>받을 수 있는 양은 그 수리처의 수리 중 재고다(3단계 확정 결정 ⑥: 보낸 건과 짝 맞추지 않고 재고로 막는다. 기준일에 수리처에 있던 장비도 같은 방식).
 */
@Service
public class RepairService {

    private static final String REPAIR = "REPAIR";

    private final StockLedger ledger;
    private final ProductLookup products;
    private final LocationLookup locations;
    private final SerialEquipments equipments;
    private final StockTransactionRepository transactions;

    RepairService(
            StockLedger ledger,
            ProductLookup products,
            LocationLookup locations,
            SerialEquipments equipments,
            StockTransactionRepository transactions) {
        this.ledger = ledger;
        this.products = products;
        this.locations = locations;
        this.equipments = equipments;
        this.transactions = transactions;
    }

    /**
     * 유형 REPAIR_OUT: 자사 창고 −, 수리처 + (수리 중). 상태·소유는 줄마다 보낸 그대로 두고 장비는 수리 중이 된다.
     *
     * <p>검사 순서: 업무 날짜 → 줄(정상·불량만 {@code lines[i].stockCondition NOT_ALLOWED}, 소유 칸) → 제품(없음 400) → 시리얼 장비 수({@code
     * SERIAL_COUNT_MISMATCH}) → 위치(출발: 없음·자사 창고 아님 400, 수리처: 없음·수리처 아님 400, 사용 중지 {@code LOCATION_INACTIVE}) → 실사 잠금
     * → 현재 재고({@code STOCK_INSUFFICIENT}·{@code STOCK_NEGATIVE_ON_PAST_DATE}, 정상 재고가 배정보다 적어지면 {@code ALLOCATION_SHORTAGE}) →
     * 장비({@code EQUIPMENT_STATE_INVALID}·{@code EQUIPMENT_DATE_ORDER}, 배정된 장비는 막힘).
     *
     * @param canCorrectRecords {@code RECORD_CORRECT}가 있으면 7일보다 지난 날짜와 실사 중 범위도 된다
     * @return 만든 처리 묶음 id
     */
    @Transactional
    public UUID repairOut(RepairCommand.Out command, String requestId, boolean canCorrectRecords, UUID actorId) {
        LocalDate date = command.businessDate();
        ledger.checkDate(date, canCorrectRecords);
        List<OutLine> lines = command.lines();
        List<StockKey> fromKeys = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            OutLine line = lines.get(i);
            if (line.stockCondition() != StockCondition.AVAILABLE
                    && line.stockCondition() != StockCondition.DEFECTIVE) {
                throw BusinessException.invalidField(
                        "lines[" + i + "].stockCondition", "NOT_ALLOWED", "정상·불량 재고만 수리 보낼 수 있습니다");
            }
            fromKeys.add(StockKey.of(
                    line.productId(),
                    line.fromLocationId(),
                    line.stockCondition(),
                    line.ownerType(),
                    line.ownerPartnerId(),
                    "lines[" + i + "].ownerPartnerId"));
        }
        Map<UUID, ProductSnapshot> productById = lockProducts(lines.stream().map(OutLine::productId));
        Set<UUID> seen = new HashSet<>();
        for (int i = 0; i < lines.size(); i++) {
            OutLine line = lines.get(i);
            SerialLines.check(
                    product(productById, line.productId(), i),
                    line.equipmentIds(),
                    line.quantity(),
                    i,
                    "lines[" + i + "].equipmentIds",
                    seen);
        }
        Map<UUID, LocationSnapshot> locationById = locations.lockForStock(
                Stream.concat(lines.stream().map(OutLine::fromLocationId), Stream.of(command.repairLocationId()))
                        .distinct()
                        .toList());
        for (int i = 0; i < lines.size(); i++) {
            checkInternal(locationById.get(lines.get(i).fromLocationId()), "lines[" + i + "].fromLocationId");
        }
        LocationSnapshot repair = repairLocation(locationById.get(command.repairLocationId()));
        if (!repair.active()) {
            throw new BusinessException(ErrorCode.LOCATION_INACTIVE, null, null, Map.of("locationId", repair.id()));
        }
        List<StockKey> toKeys = fromKeys.stream()
                .map(k -> new StockKey(
                        k.productId(), repair.id(), StockCondition.IN_REPAIR, k.ownerType(), k.ownerPartnerId()))
                .toList();
        ledger.checkCounting(Stream.concat(fromKeys.stream(), toKeys.stream()).toList(), canCorrectRecords);
        StockPosting posting = new StockPosting();
        for (int i = 0; i < lines.size(); i++) {
            posting.add(fromKeys.get(i), -lines.get(i).quantity());
            posting.add(toKeys.get(i), lines.get(i).quantity());
        }
        ledger.apply(posting, date);
        List<EquipmentAt> expected = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            for (UUID equipmentId : lines.get(i).equipmentIds()) {
                expected.add(at(equipmentId, fromKeys.get(i)));
            }
        }
        if (!expected.isEmpty()) {
            equipments.lockAt(expected, date);
        }

        StockTransaction transaction =
                ledger.start(TransactionType.REPAIR_OUT, date, requestId, command.note(), actorId);
        List<LedgerEntry> entries = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            OutLine line = lines.get(i);
            ProductSnapshot product = productById.get(line.productId());
            if (product.serialManaged()) {
                for (UUID equipmentId : line.equipmentIds()) {
                    addPair(transaction, entries, fromKeys.get(i), toKeys.get(i), 1, product, equipmentId, equipmentId);
                }
            } else {
                addPair(transaction, entries, fromKeys.get(i), toKeys.get(i), line.quantity(), product, null, null);
            }
        }
        List<LedgerEntry> saved = ledger.write(entries);
        recordArrivals(saved, TransactionType.REPAIR_OUT, date, command.note(), actorId);
        return transaction.id();
    }

    /**
     * 유형 REPAIR_IN: 수리처 − (수리 중), 자사 창고 + (검수 대기). 같은 장비가 돌아오면 그 장비가 검수 대기가 된다. 다른 시리얼로 돌아오면 새 장비를 만들어 받고,
     * 원래 장비는 교체됨으로 끝내 새 장비와 잇고 보증을 새 장비로 승계한다.
     *
     * <p>검사 순서: 업무 날짜 → 원래 처리(없음 400, 수리 보내기·초기 재고가 아니면 400 {@code sourceTransactionId INVALID}) → 줄(소유 칸) → 제품(없음
     * 400) → 시리얼 장비 수({@code SERIAL_COUNT_MISMATCH}) → 위치(수리처: 없음·수리처 아님 400, 받을 위치: 없음·자사 창고 아님 400, 사용 중지 {@code
     * LOCATION_INACTIVE}) → 실사 잠금 → 수리처 재고({@code STOCK_INSUFFICIENT}·{@code STOCK_NEGATIVE_ON_PAST_DATE}) → 장비({@code
     * EQUIPMENT_STATE_INVALID}·{@code EQUIPMENT_DATE_ORDER}) → 새 시리얼 겹침({@code SERIAL_DUPLICATE}).
     *
     * @param canCorrectRecords {@code RECORD_CORRECT}가 있으면 7일보다 지난 날짜와 실사 중 범위도 된다
     * @return 만든 처리 묶음 id
     */
    @Transactional
    public UUID repairIn(RepairCommand.In command, String requestId, boolean canCorrectRecords, UUID actorId) {
        LocalDate date = command.businessDate();
        ledger.checkDate(date, canCorrectRecords);
        StockTransaction source = command.sourceTransactionId() == null ? null : source(command.sourceTransactionId());
        List<InLine> lines = command.lines();
        List<StockKey> fromKeys = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            InLine line = lines.get(i);
            fromKeys.add(StockKey.of(
                    line.productId(),
                    command.repairLocationId(),
                    StockCondition.IN_REPAIR,
                    line.ownerType(),
                    line.ownerPartnerId(),
                    "lines[" + i + "].ownerPartnerId"));
        }
        Map<UUID, ProductSnapshot> productById = lockProducts(lines.stream().map(InLine::productId));
        Set<UUID> seen = new HashSet<>();
        for (int i = 0; i < lines.size(); i++) {
            InLine line = lines.get(i);
            SerialLines.check(
                    product(productById, line.productId(), i),
                    line.equipment().stream().map(Returned::equipmentId).toList(),
                    line.quantity(),
                    i,
                    "lines[" + i + "].equipment",
                    seen);
        }
        Map<UUID, LocationSnapshot> locationById =
                locations.lockForStock(Stream.of(command.repairLocationId(), command.toLocationId())
                        .distinct()
                        .toList());
        repairLocation(locationById.get(command.repairLocationId()));
        LocationSnapshot to = locationById.get(command.toLocationId());
        checkInternal(to, "toLocationId");
        if (!to.active()) {
            throw new BusinessException(ErrorCode.LOCATION_INACTIVE, null, null, Map.of("locationId", to.id()));
        }
        List<StockKey> toKeys = fromKeys.stream()
                .map(k -> new StockKey(
                        k.productId(), to.id(), StockCondition.INSPECTION, k.ownerType(), k.ownerPartnerId()))
                .toList();
        ledger.checkCounting(Stream.concat(fromKeys.stream(), toKeys.stream()).toList(), canCorrectRecords);
        StockPosting posting = new StockPosting();
        for (int i = 0; i < lines.size(); i++) {
            posting.add(fromKeys.get(i), -lines.get(i).quantity());
            posting.add(toKeys.get(i), lines.get(i).quantity());
        }
        ledger.apply(posting, date);
        List<EquipmentAt> expected = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            for (Returned returned : lines.get(i).equipment()) {
                expected.add(at(returned.equipmentId(), fromKeys.get(i)));
            }
        }
        Map<UUID, String> serials = expected.isEmpty() ? Map.of() : equipments.lockAt(expected, date);

        // 다른 시리얼로 돌아온 장비는 새 장비를 먼저 만든다(원장 줄이 새 장비를 가리킨다).
        List<Returned> replaced = new ArrayList<>();
        List<NewEquipment> created = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            for (Returned returned : lines.get(i).equipment()) {
                String newSerial = blankToNull(returned.newSerialNo());
                if (newSerial != null && !newSerial.equals(serials.get(returned.equipmentId()))) {
                    StockKey key = toKeys.get(i);
                    replaced.add(returned);
                    created.add(new NewEquipment(
                            key.productId(),
                            newSerial,
                            key.locationId(),
                            key.condition(),
                            key.ownerType(),
                            key.ownerPartnerId(),
                            date));
                }
            }
        }
        Map<UUID, UUID> newIdByOriginal = new HashMap<>();
        if (!created.isEmpty()) {
            List<UUID> ids = equipments.create(created, actorId);
            for (int i = 0; i < replaced.size(); i++) {
                newIdByOriginal.put(replaced.get(i).equipmentId(), ids.get(i));
            }
        }

        StockTransaction transaction = source == null
                ? ledger.start(TransactionType.REPAIR_IN, date, requestId, command.note(), actorId)
                : ledger.start(
                        TransactionType.REPAIR_IN,
                        date,
                        requestId,
                        command.note(),
                        t -> t.from(
                                ErrorAdjustmentService.SOURCE_STOCK_TRANSACTION,
                                source.id(),
                                null,
                                source.transactionNo()),
                        actorId);
        List<LedgerEntry> entries = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            InLine line = lines.get(i);
            ProductSnapshot product = productById.get(line.productId());
            if (product.serialManaged()) {
                for (Returned returned : line.equipment()) {
                    UUID arrived = newIdByOriginal.getOrDefault(returned.equipmentId(), returned.equipmentId());
                    addPair(
                            transaction,
                            entries,
                            fromKeys.get(i),
                            toKeys.get(i),
                            1,
                            product,
                            returned.equipmentId(),
                            arrived);
                }
            } else {
                addPair(transaction, entries, fromKeys.get(i), toKeys.get(i), line.quantity(), product, null, null);
            }
        }
        List<LedgerEntry> saved = ledger.write(entries);
        recordArrivals(saved, TransactionType.REPAIR_IN, date, command.note(), actorId);
        if (!newIdByOriginal.isEmpty()) {
            List<Replacement> replacements = saved.stream()
                    .filter(e -> e.quantityDelta() < 0 && newIdByOriginal.containsKey(e.equipmentId()))
                    .map(e -> new Replacement(
                            e.equipmentId(),
                            newIdByOriginal.get(e.equipmentId()),
                            TransactionType.REPAIR_IN.name(),
                            date,
                            e.id(),
                            command.note()))
                    .toList();
            equipments.recordReplacement(replacements, actorId);
        }
        return transaction.id();
    }

    /** 원래 수리 보낸 처리(또는 수리처 초기 재고). 확정된 수리 보내기·초기 재고만. */
    private StockTransaction source(UUID id) {
        StockTransaction source = transactions
                .findForUpdate(id)
                .orElseThrow(() -> BusinessException.invalidField("sourceTransactionId", "NOT_FOUND", "없는 처리입니다"));
        if (!source.posted()
                || (source.transactionType() != TransactionType.REPAIR_OUT
                        && source.transactionType() != TransactionType.OPENING)) {
            throw BusinessException.invalidField("sourceTransactionId", "INVALID", "수리 보내기나 초기 재고 처리가 아닙니다");
        }
        return source;
    }

    private Map<UUID, ProductSnapshot> lockProducts(Stream<UUID> ids) {
        return products.lockForStock(ids.distinct().toList());
    }

    private static ProductSnapshot product(Map<UUID, ProductSnapshot> productById, UUID productId, int index) {
        ProductSnapshot product = productById.get(productId);
        if (product == null) {
            throw BusinessException.invalidField("lines[" + index + "].productId", "NOT_FOUND", "없는 제품입니다");
        }
        return product;
    }

    /** 들어온 줄(+)의 장비를 그 자리로 옮기고 이력을 남긴다. 새로 만든 장비는 자리 그대로 이력만 남는다. */
    private void recordArrivals(
            List<LedgerEntry> saved, TransactionType type, LocalDate date, String note, UUID actorId) {
        List<LedgerEvent> events = saved.stream()
                .filter(entry -> entry.equipmentId() != null && entry.quantityDelta() > 0)
                .map(entry -> new LedgerEvent(
                        entry.equipmentId(),
                        type.name(),
                        date,
                        entry.locationId(),
                        entry.stockCondition(),
                        entry.id(),
                        note))
                .toList();
        if (!events.isEmpty()) {
            equipments.recordLedger(events, actorId);
        }
    }

    /** 나가는 줄과 들어오는 줄을 같은 pairId로 넣는다. 장비가 바뀌면(다른 시리얼) 두 줄의 장비가 다르다. */
    private static void addPair(
            StockTransaction transaction,
            List<LedgerEntry> entries,
            StockKey from,
            StockKey to,
            int quantity,
            ProductSnapshot product,
            UUID leaving,
            UUID arriving) {
        UUID pairId = UUID.randomUUID();
        entries.add(transaction.line(entries.size() + 1, from, -quantity, product, leaving, pairId, null));
        entries.add(transaction.line(entries.size() + 1, to, quantity, product, arriving, pairId, null));
    }

    private static EquipmentAt at(UUID equipmentId, StockKey key) {
        return new EquipmentAt(
                equipmentId, key.productId(), key.locationId(), key.condition(), key.ownerType(), key.ownerPartnerId());
    }

    private static LocationSnapshot repairLocation(LocationSnapshot location) {
        if (location == null) {
            throw BusinessException.invalidField("repairLocationId", "NOT_FOUND", "없는 위치입니다");
        }
        if (!REPAIR.equals(location.locationType())) {
            throw BusinessException.invalidField("repairLocationId", "NOT_REPAIR", "수리처 위치가 아닙니다");
        }
        return location;
    }

    private static void checkInternal(LocationSnapshot location, String field) {
        if (location == null) {
            throw BusinessException.invalidField(field, "NOT_FOUND", "없는 위치입니다");
        }
        if (!location.internal()) {
            throw BusinessException.invalidField(field, "NOT_INTERNAL", "자사 창고 위치가 아닙니다");
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
