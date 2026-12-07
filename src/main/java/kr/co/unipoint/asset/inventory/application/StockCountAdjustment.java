package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.SerialEquipments;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.EquipmentAt;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.Known;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.LedgerEvent;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.NewEquipment;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.RemovalEvent;
import kr.co.unipoint.asset.inventory.domain.LedgerEntry;
import kr.co.unipoint.asset.inventory.domain.StockCount;
import kr.co.unipoint.asset.inventory.domain.StockCountItems;
import kr.co.unipoint.asset.inventory.domain.StockCountItems.Line;
import kr.co.unipoint.asset.inventory.domain.StockCountItems.Serial;
import kr.co.unipoint.asset.inventory.domain.StockCountItems.SerialResult;
import kr.co.unipoint.asset.inventory.domain.StockCountRepository;
import kr.co.unipoint.asset.inventory.domain.StockKey;
import kr.co.unipoint.asset.inventory.domain.StockPosting;
import kr.co.unipoint.asset.inventory.domain.StockTransaction;
import kr.co.unipoint.asset.inventory.domain.TransactionType;
import kr.co.unipoint.asset.product.api.ProductLookup;
import kr.co.unipoint.asset.product.api.ProductSnapshot;
import org.springframework.stereotype.Component;

/**
 * 승인한 실사 차이를 실사 조정({@code ADJUSTMENT})으로 한 묶음에 기록한다 (재고 원장 처리 규칙 12.1 ⑤·12.2·12.3, INV-49). 업무 날짜는 실사 기준일이고
 * 7일 제한은 없지만 마감된 달·지난 날짜 음수 검사는 한다(9.2).
 *
 * <ul>
 *   <li>시리얼 없는 제품: 품목마다 실물 − 장부 한 줄
 *   <li>장부에만 있는 장비: −1, 장비는 분실(LOST)
 *   <li>실물에만 있는 시리얼: 분실 장비(같은 실사에서 방금 분실로 한 다른 자리 장비 포함)면 +1로 되돌리고, 처음 보는 시리얼이면 새 장비로 +1. 빈 값(미확인)은
 *       미확인 장비를 새로 만든다. 소유가 다르거나 재고에 있는 장비는 입력할 때 막지만, 그 뒤 바뀌었으면 400 {@code EQUIPMENT_STATE_INVALID}
 * </ul>
 */
@Component
class StockCountAdjustment {

    static final String SOURCE_STOCK_COUNT = "STOCK_COUNT";
    static final String REASON_COUNT_DIFF = "COUNT_DIFF";

    private final StockLedger ledger;
    private final StockCountRepository counts;
    private final StockCountItems items;
    private final ProductLookup products;
    private final SerialEquipments equipments;

    StockCountAdjustment(
            StockLedger ledger,
            StockCountRepository counts,
            StockCountItems items,
            ProductLookup products,
            SerialEquipments equipments) {
        this.ledger = ledger;
        this.counts = counts;
        this.items = items;
        this.products = products;
        this.equipments = equipments;
    }

    /**
     * 실사를 끝내고(잠금을 먼저 풀어 조정 자체가 실사 잠금에 걸리지 않게 한다) 차이를 기록한다. 나가는 줄과 들어오는 줄을 나눠 쓰므로 배정은 둘 다 쓴 뒤 본다(A 위치에서
     * 분실, B 위치에서 발견된 배정 장비가 막히지 않는다).
     */
    void apply(StockCount count, UUID actorId) {
        ledger.deferAllocationChecks(() -> {
            record(count, actorId);
            return null;
        });
    }

    private void record(StockCount count, UUID actorId) {
        count.approve(actorId);
        counts.saveAndFlush(count);
        LocalDate date = count.baseDate();
        ledger.checkDate(date, true);

        List<Line> lines = items.lines(count.id());
        Map<UUID, Line> lineById = new HashMap<>();
        lines.forEach(line -> lineById.put(line.id(), line));
        Map<UUID, List<Serial>> serialsByLine = new LinkedHashMap<>();
        for (Serial s : items.serials(count.id())) {
            if (s.result() != SerialResult.MATCHED) {
                serialsByLine
                        .computeIfAbsent(s.lineId(), id -> new ArrayList<>())
                        .add(s);
            }
        }
        Map<UUID, ProductSnapshot> productById = products.lockForStock(
                lines.stream().map(line -> line.key().productId()).distinct().toList());

        StockPosting posting = new StockPosting();
        List<Line> quantityLines = new ArrayList<>();
        List<Serial> missing = new ArrayList<>();
        List<Serial> unexpected = new ArrayList<>();
        for (Line line : lines) {
            if (productById.get(line.key().productId()).serialManaged()) {
                for (Serial s : serialsByLine.getOrDefault(line.id(), List.of())) {
                    if (s.result() == SerialResult.MISSING) {
                        missing.add(s);
                        posting.add(line.key(), -1);
                    } else {
                        unexpected.add(s);
                        posting.add(line.key(), 1);
                    }
                }
            } else if (line.countedQuantity() != line.bookQuantity()) {
                quantityLines.add(line);
                posting.add(line.key(), line.countedQuantity() - line.bookQuantity());
            }
        }
        ledger.apply(posting, date);
        StockTransaction transaction = ledger.start(
                TransactionType.ADJUSTMENT,
                date,
                "STOCK_COUNT-" + count.id(),
                null,
                t -> {
                    t.from(SOURCE_STOCK_COUNT, count.id(), null, count.countNo());
                    t.because(REASON_COUNT_DIFF, "실사 " + count.countNo() + " 차이 반영");
                },
                actorId);

        // 나가는 줄: 수량 차이와 장부에만 있는 장비(분실)
        if (!missing.isEmpty()) {
            equipments.lockAt(
                    missing.stream()
                            .map(s ->
                                    at(s.equipmentId(), lineById.get(s.lineId()).key()))
                            .toList(),
                    date);
        }
        List<LedgerEntry> out = new ArrayList<>();
        for (Line line : quantityLines) {
            out.add(transaction.line(
                    out.size() + 1,
                    line.key(),
                    line.countedQuantity() - line.bookQuantity(),
                    productById.get(line.key().productId()),
                    null,
                    null,
                    null));
        }
        for (Serial s : missing) {
            StockKey key = lineById.get(s.lineId()).key();
            out.add(transaction.line(
                    out.size() + 1, key, -1, productById.get(key.productId()), s.equipmentId(), null, null));
        }
        int written = 0;
        if (!out.isEmpty()) {
            List<LedgerEntry> saved = ledger.write(out);
            written = saved.size();
            List<RemovalEvent> losses = saved.stream()
                    .filter(entry -> entry.equipmentId() != null)
                    .map(entry -> new RemovalEvent(
                            entry.equipmentId(), TransactionType.ADJUSTMENT.name(), date, entry.id(), null, false))
                    .toList();
            if (!losses.isEmpty()) {
                equipments.recordRemoval(losses, actorId);
            }
        }

        // 들어오는 줄: 실물에만 있는 장비. 분실 장비는 되돌리고(같은 실사에서 방금 분실 처리한 장비 포함) 나머지는 새로 만든다
        if (!unexpected.isEmpty()) {
            List<UUID> equipmentIds = equipmentFor(unexpected, lineById, date, actorId);
            List<LedgerEntry> in = new ArrayList<>();
            for (int i = 0; i < unexpected.size(); i++) {
                StockKey key = lineById.get(unexpected.get(i).lineId()).key();
                in.add(transaction.line(
                        written + in.size() + 1,
                        key,
                        1,
                        productById.get(key.productId()),
                        equipmentIds.get(i),
                        null,
                        null));
            }
            List<LedgerEntry> saved = ledger.write(in);
            equipments.recordLedger(
                    saved.stream()
                            .map(entry -> new LedgerEvent(
                                    entry.equipmentId(),
                                    TransactionType.ADJUSTMENT.name(),
                                    date,
                                    entry.locationId(),
                                    entry.stockCondition(),
                                    entry.id(),
                                    null))
                            .toList(),
                    actorId);
        }
        count.adjustedBy(transaction.id());
        counts.saveAndFlush(count);
    }

    /** 실물에만 있는 장비의 id(요청 순서). 같은 제품의 분실 장비를 시리얼로 찾아 되돌리고, 처음 보는 시리얼은 새로 만든다. */
    private List<UUID> equipmentFor(List<Serial> unexpected, Map<UUID, Line> lineById, LocalDate date, UUID actorId) {
        Map<UUID, List<String>> serialsByProduct = new LinkedHashMap<>();
        for (Serial s : unexpected) {
            if (!s.serialNo().isEmpty()) {
                serialsByProduct
                        .computeIfAbsent(lineById.get(s.lineId()).key().productId(), p -> new ArrayList<>())
                        .add(s.serialNo());
            }
        }
        Map<UUID, Map<String, Known>> known = new HashMap<>();
        serialsByProduct.forEach((productId, serials) -> known.put(productId, equipments.bySerial(productId, serials)));
        UUID[] ids = new UUID[unexpected.size()];
        List<NewEquipment> fresh = new ArrayList<>();
        List<Integer> freshAt = new ArrayList<>();
        for (int i = 0; i < unexpected.size(); i++) {
            Serial s = unexpected.get(i);
            StockKey key = lineById.get(s.lineId()).key();
            Known found = s.serialNo().isEmpty()
                    ? null
                    : known.getOrDefault(key.productId(), Map.of()).get(s.serialNo());
            if (found != null) {
                if (!found.lost()
                        || found.ownerType() != key.ownerType()
                        || !Objects.equals(found.ownerPartnerId(), key.ownerPartnerId())) {
                    throw new BusinessException(
                            ErrorCode.EQUIPMENT_STATE_INVALID,
                            null,
                            "INV-21",
                            Map.of("equipmentIds", List.of(found.equipmentId())));
                }
                ids[i] = found.equipmentId();
            } else {
                fresh.add(new NewEquipment(
                        key.productId(),
                        s.serialNo().isEmpty() ? null : s.serialNo(),
                        key.locationId(),
                        key.condition(),
                        key.ownerType(),
                        key.ownerPartnerId(),
                        date));
                freshAt.add(i);
            }
        }
        if (!fresh.isEmpty()) {
            List<UUID> created = equipments.create(fresh, actorId);
            for (int i = 0; i < created.size(); i++) {
                ids[freshAt.get(i)] = created.get(i);
            }
        }
        return List.of(ids);
    }

    private static EquipmentAt at(UUID equipmentId, StockKey key) {
        return new EquipmentAt(
                equipmentId, key.productId(), key.locationId(), key.condition(), key.ownerType(), key.ownerPartnerId());
    }
}
