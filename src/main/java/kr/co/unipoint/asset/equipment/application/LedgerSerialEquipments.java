package kr.co.unipoint.asset.equipment.application;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.equipment.domain.Equipment;
import kr.co.unipoint.asset.equipment.domain.EquipmentEvent;
import kr.co.unipoint.asset.equipment.domain.EquipmentEventRepository;
import kr.co.unipoint.asset.equipment.domain.EquipmentRepository;
import kr.co.unipoint.asset.equipment.domain.EquipmentStatus;
import kr.co.unipoint.asset.equipment.domain.OriginType;
import kr.co.unipoint.asset.equipment.domain.ProductSerial;
import kr.co.unipoint.asset.equipment.domain.Warranties;
import kr.co.unipoint.asset.inventory.api.SerialEquipments;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import org.springframework.stereotype.Component;

/** inventory가 부르는 시리얼 장비 쪽 일의 구현. 순서와 오류는 {@link SerialEquipments}를 본다. */
@Component
class LedgerSerialEquipments implements SerialEquipments {

    private static final String REVERSAL = "REVERSAL";

    private final EquipmentRepository equipment;
    private final EquipmentEventRepository events;
    private final EquipmentQueries queries;
    private final SerialDuplicates serials;
    private final Warranties warranties;

    LedgerSerialEquipments(
            EquipmentRepository equipment,
            EquipmentEventRepository events,
            EquipmentQueries queries,
            SerialDuplicates serials,
            Warranties warranties) {
        this.equipment = equipment;
        this.events = events;
        this.queries = queries;
        this.serials = serials;
        this.warranties = warranties;
    }

    @Override
    public List<UUID> create(List<NewEquipment> requested, UUID actorId) {
        serials.check(requested.stream()
                .map(e -> new ProductSerial(e.productId(), e.serialNo()))
                .toList());
        Map<UUID, String> types = queries.findLocationTypes(
                requested.stream().map(NewEquipment::locationId).collect(Collectors.toSet()));
        List<Equipment> created = requested.stream()
                .map(e -> Equipment.inStock(
                        e.productId(),
                        e.serialNo(),
                        e.locationId(),
                        statusAt(types, e.locationId(), e.stockCondition()),
                        e.ownerType(),
                        e.ownerPartnerId(),
                        e.businessDate(),
                        actorId))
                .toList();
        return serials.save(() ->
                equipment.saveAllAndFlush(created).stream().map(Equipment::id).toList());
    }

    @Override
    public Map<UUID, String> lockAt(Collection<EquipmentAt> expected, LocalDate businessDate) {
        Map<UUID, Equipment> byId =
                lockRows(expected.stream().map(EquipmentAt::equipmentId).toList());
        Map<UUID, String> types = queries.findLocationTypes(
                expected.stream().map(EquipmentAt::locationId).collect(Collectors.toSet()));
        List<UUID> invalid = new ArrayList<>();
        List<UUID> later = new ArrayList<>();
        Map<UUID, String> serials = new HashMap<>();
        for (EquipmentAt at : expected) {
            Equipment e = byId.get(at.equipmentId());
            if (e == null
                    || !e.productId().equals(at.productId())
                    || !Objects.equals(e.currentLocationId(), at.locationId())
                    || e.status() != statusAt(types, at.locationId(), at.stockCondition())
                    || e.ownerType() != at.ownerType()
                    || !Objects.equals(e.ownerPartnerId(), at.ownerPartnerId())) {
                invalid.add(at.equipmentId());
            } else {
                if (e.lastEventDate().isAfter(businessDate)) {
                    later.add(e.id());
                }
                serials.put(e.id(), e.serialNo());
            }
        }
        if (!invalid.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.EQUIPMENT_STATE_INVALID, null, "INV-21", Map.of("equipmentIds", invalid));
        }
        if (!later.isEmpty()) {
            throw new BusinessException(ErrorCode.EQUIPMENT_DATE_ORDER, null, "INV-22", Map.of("equipmentIds", later));
        }
        return serials;
    }

    /** 이력이 하나도 없는 장비는 이 처리에서 만든 것이므로 이전 상태·위치를 비운다. */
    @Override
    public void recordLedger(List<LedgerEvent> ledgerEvents, UUID actorId) {
        List<UUID> ids = ledgerEvents.stream().map(LedgerEvent::equipmentId).toList();
        Map<UUID, Equipment> byId = lockRows(ids);
        Set<UUID> withHistory = events.equipmentWithEvents(ids);
        Map<UUID, String> types = queries.findLocationTypes(
                ledgerEvents.stream().map(LedgerEvent::toLocationId).collect(Collectors.toSet()));
        List<EquipmentEvent> saved = new ArrayList<>();
        for (LedgerEvent event : ledgerEvents) {
            Equipment e = byId.get(event.equipmentId());
            boolean created = !withHistory.contains(e.id());
            EquipmentStatus to = statusAt(types, event.toLocationId(), event.toCondition());
            saved.add(EquipmentEvent.ledger(
                    e.id(),
                    event.eventType(),
                    event.businessDate(),
                    created ? null : e.status(),
                    to,
                    created ? null : e.currentLocationId(),
                    event.toLocationId(),
                    event.ledgerEntryId(),
                    event.note(),
                    actorId));
            if (!created) {
                e.moveTo(event.toLocationId(), to, event.businessDate(), actorId);
                if (event.toOwnerType() != null) {
                    e.changeOwner(event.toOwnerType(), event.toOwnerPartnerId(), actorId);
                }
            }
        }
        equipment.saveAllAndFlush(byId.values());
        events.saveAllAndFlush(saved);
    }

    @Override
    public void recordTempInstall(Collection<UUID> equipmentIds, UUID projectId, UUID actorId) {
        Map<UUID, Equipment> byId = lockRows(equipmentIds);
        byId.values().forEach(e -> e.installFor(projectId, actorId));
        equipment.saveAllAndFlush(byId.values());
        detachPassedOnWarranties(byId.values(), actorId);
    }

    /** 교체로 보증을 넘긴 장비가 다시 고객에게 가면 넘긴 보증을 끊는다({@link Warranties#detachPassedOn}). */
    private void detachPassedOnWarranties(Collection<Equipment> sent, UUID actorId) {
        sent.stream()
                .filter(e -> e.replacedByEquipmentId() != null)
                .forEach(e -> warranties.detachPassedOn(e.id(), actorId));
    }

    @Override
    public void recordDelivery(List<DeliveryEvent> deliveryEvents, UUID actorId) {
        Map<UUID, Equipment> byId =
                lockRows(deliveryEvents.stream().map(DeliveryEvent::equipmentId).toList());
        Map<UUID, LocalDate> lastDates = queries.findLastEventDates(deliveryEvents.stream()
                .filter(event -> REVERSAL.equals(event.eventType()))
                .map(DeliveryEvent::equipmentId)
                .toList());
        List<EquipmentEvent> saved = new ArrayList<>();
        for (DeliveryEvent event : deliveryEvents) {
            Equipment e = byId.get(event.equipmentId());
            saved.add(EquipmentEvent.ledger(
                    e.id(),
                    event.eventType(),
                    event.businessDate(),
                    e.status(),
                    EquipmentStatus.DELIVERED,
                    e.currentLocationId(),
                    null,
                    event.ledgerEntryId(),
                    event.note(),
                    actorId));
            e.deliver(
                    event.projectId(),
                    event.deliveredPartnerId(),
                    lastDates.getOrDefault(e.id(), event.businessDate()),
                    actorId);
        }
        equipment.saveAllAndFlush(byId.values());
        events.saveAllAndFlush(saved);
        detachPassedOnWarranties(byId.values(), actorId);
    }

    @Override
    public void lock(Collection<UUID> equipmentIds) {
        lockRows(Set.copyOf(equipmentIds));
    }

    @Override
    public void recordReversal(List<ReversalEvent> reversalEvents, UUID actorId) {
        Map<UUID, Equipment> byId =
                lockRows(reversalEvents.stream().map(ReversalEvent::equipmentId).toList());
        Map<UUID, LocalDate> lastDates = queries.findLastEventDates(byId.keySet());
        Map<UUID, String> types = queries.findLocationTypes(reversalEvents.stream()
                .map(ReversalEvent::toLocationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet()));
        List<EquipmentEvent> saved = new ArrayList<>();
        List<UUID> cancelled = new ArrayList<>();
        for (ReversalEvent event : reversalEvents) {
            Equipment e = byId.get(event.equipmentId());
            EquipmentStatus to = event.toLocationId() == null
                    ? EquipmentStatus.RECEIPT_CANCELLED
                    : statusAt(types, event.toLocationId(), event.toCondition());
            saved.add(EquipmentEvent.ledger(
                    e.id(),
                    REVERSAL,
                    event.businessDate(),
                    e.status(),
                    to,
                    e.currentLocationId(),
                    event.toLocationId(),
                    event.ledgerEntryId(),
                    event.note(),
                    actorId));
            if (event.toLocationId() == null) {
                e.cancelReceipt(event.businessDate(), actorId);
                cancelled.add(e.id());
            } else {
                e.moveBack(event.toLocationId(), to, lastDates.getOrDefault(e.id(), event.businessDate()), actorId);
                if (event.toOwnerType() != null) {
                    e.changeOwner(event.toOwnerType(), event.toOwnerPartnerId(), actorId);
                }
            }
        }
        equipment.saveAllAndFlush(byId.values());
        events.saveAllAndFlush(saved);
        unlinkSupplierExchange(cancelled, actorId);
    }

    /** 입고를 취소한 장비를 대신 받은 것으로 이어 둔 공급사 반품 장비의 연결을 끊는다(EQ11). */
    private void unlinkSupplierExchange(Collection<UUID> cancelledIds, UUID actorId) {
        if (cancelledIds.isEmpty()) {
            return;
        }
        List<Equipment> returned = equipment.lockReplacedBy(cancelledIds).stream()
                .filter(e -> e.status() == EquipmentStatus.RETURNED_TO_SUPPLIER)
                .toList();
        returned.forEach(e -> e.unlinkReplacement(actorId));
        equipment.saveAllAndFlush(returned);
    }

    @Override
    public boolean hasPreCutoverDelivery() {
        return equipment.existsByOriginType(OriginType.PRE_CUTOVER_DELIVERY);
    }

    @Override
    public Map<UUID, String> serialsOf(Collection<UUID> equipmentIds) {
        return queries.findSerials(equipmentIds);
    }

    @Override
    public List<Stocked> stockedAt(Collection<Place> places) {
        Set<Place> wanted = Set.copyOf(places);
        return queries
                .findStocked(
                        places.stream().map(Place::productId).distinct().toList(),
                        places.stream().map(Place::locationId).distinct().toList())
                .stream()
                .map(row -> new Stocked(
                        row.id(),
                        row.serialNo(),
                        new Place(
                                row.productId(),
                                row.locationId(),
                                conditionOf(row.status()),
                                row.ownerType(),
                                row.ownerPartnerId())))
                .filter(s -> wanted.contains(s.place()))
                .toList();
    }

    @Override
    public Map<UUID, Stocked> placesOf(Collection<UUID> equipmentIds) {
        Map<UUID, Stocked> result = new HashMap<>();
        for (EquipmentQueries.StockedRow row : queries.findRows(equipmentIds)) {
            boolean stocked = row.locationId() != null && STOCKED.contains(row.status());
            result.put(
                    row.id(),
                    new Stocked(
                            row.id(),
                            row.serialNo(),
                            stocked
                                    ? new Place(
                                            row.productId(),
                                            row.locationId(),
                                            conditionOf(row.status()),
                                            row.ownerType(),
                                            row.ownerPartnerId())
                                    : null));
        }
        return result;
    }

    @Override
    public Map<String, Known> bySerial(UUID productId, Collection<String> serialNos) {
        Map<String, Known> result = new HashMap<>();
        for (EquipmentQueries.StockedRow row : queries.findBySerial(productId, serialNos)) {
            boolean stocked = row.locationId() != null && STOCKED.contains(row.status());
            result.put(
                    row.serialNo(),
                    new Known(
                            row.id(),
                            row.status() == EquipmentStatus.LOST,
                            stocked
                                    ? new Place(
                                            row.productId(),
                                            row.locationId(),
                                            conditionOf(row.status()),
                                            row.ownerType(),
                                            row.ownerPartnerId())
                                    : null,
                            row.ownerType(),
                            row.ownerPartnerId()));
        }
        return result;
    }

    /** 재고에 있는 장비 상태. */
    private static final Set<EquipmentStatus> STOCKED = Set.of(
            EquipmentStatus.IN_STOCK, EquipmentStatus.INSPECTION, EquipmentStatus.DEFECTIVE, EquipmentStatus.IN_REPAIR);

    @Override
    public void recordRemoval(List<RemovalEvent> removalEvents, UUID actorId) {
        Map<UUID, Equipment> byId =
                lockRows(removalEvents.stream().map(RemovalEvent::equipmentId).toList());
        List<EquipmentEvent> saved = new ArrayList<>();
        for (RemovalEvent event : removalEvents) {
            Equipment e = byId.get(event.equipmentId());
            saved.add(EquipmentEvent.ledger(
                    e.id(),
                    event.eventType(),
                    event.businessDate(),
                    e.status(),
                    event.neverReceived() ? EquipmentStatus.RECEIPT_CANCELLED : EquipmentStatus.LOST,
                    e.currentLocationId(),
                    null,
                    event.ledgerEntryId(),
                    event.note(),
                    actorId));
            if (event.neverReceived()) {
                e.cancelReceipt(event.businessDate(), actorId);
            } else {
                e.lose(event.businessDate(), actorId);
            }
        }
        equipment.saveAllAndFlush(byId.values());
        events.saveAllAndFlush(saved);
    }

    @Override
    public void recordReplacement(List<Replacement> replacements, UUID actorId) {
        Map<UUID, Equipment> byId =
                lockRows(replacements.stream().map(Replacement::equipmentId).toList());
        List<EquipmentEvent> saved = new ArrayList<>();
        for (Replacement replacement : replacements) {
            Equipment e = byId.get(replacement.equipmentId());
            saved.add(EquipmentEvent.ledger(
                    e.id(),
                    replacement.eventType(),
                    replacement.businessDate(),
                    e.status(),
                    EquipmentStatus.REPLACED,
                    e.currentLocationId(),
                    null,
                    replacement.ledgerEntryId(),
                    replacement.note(),
                    actorId));
            e.replaceWith(replacement.newEquipmentId(), replacement.businessDate(), actorId);
        }
        equipment.saveAllAndFlush(byId.values());
        events.saveAllAndFlush(saved);
        for (Replacement replacement : replacements) {
            warranties.inherit(replacement.equipmentId(), replacement.newEquipmentId(), actorId);
        }
    }

    @Override
    public void recordDisposal(List<EndEvent> endEvents, UUID actorId) {
        Map<UUID, Equipment> byId =
                lockRows(endEvents.stream().map(EndEvent::equipmentId).toList());
        List<EquipmentEvent> saved = new ArrayList<>();
        for (EndEvent event : endEvents) {
            Equipment e = byId.get(event.equipmentId());
            saved.add(EquipmentEvent.ledger(
                    e.id(),
                    event.eventType(),
                    event.businessDate(),
                    e.status(),
                    EquipmentStatus.DISPOSED,
                    e.currentLocationId(),
                    null,
                    event.ledgerEntryId(),
                    event.note(),
                    actorId));
            e.dispose(event.businessDate(), actorId);
        }
        equipment.saveAllAndFlush(byId.values());
        events.saveAllAndFlush(saved);
    }

    @Override
    public void recordTransferOut(List<EndEvent> endEvents, UUID actorId) {
        Map<UUID, Equipment> byId =
                lockRows(endEvents.stream().map(EndEvent::equipmentId).toList());
        List<EquipmentEvent> saved = new ArrayList<>();
        for (EndEvent event : endEvents) {
            Equipment e = byId.get(event.equipmentId());
            saved.add(EquipmentEvent.ledger(
                    e.id(),
                    event.eventType(),
                    event.businessDate(),
                    e.status(),
                    EquipmentStatus.TRANSFERRED_OUT,
                    e.currentLocationId(),
                    null,
                    event.ledgerEntryId(),
                    event.note(),
                    actorId));
            e.transferOut(event.businessDate(), actorId);
        }
        equipment.saveAllAndFlush(byId.values());
        events.saveAllAndFlush(saved);
    }

    @Override
    public void recordSupplierReturn(List<EndEvent> endEvents, UUID actorId) {
        Map<UUID, Equipment> byId =
                lockRows(endEvents.stream().map(EndEvent::equipmentId).toList());
        List<EquipmentEvent> saved = new ArrayList<>();
        for (EndEvent event : endEvents) {
            Equipment e = byId.get(event.equipmentId());
            saved.add(EquipmentEvent.ledger(
                    e.id(),
                    event.eventType(),
                    event.businessDate(),
                    e.status(),
                    EquipmentStatus.RETURNED_TO_SUPPLIER,
                    e.currentLocationId(),
                    null,
                    event.ledgerEntryId(),
                    event.note(),
                    actorId));
            e.returnToSupplier(event.businessDate(), actorId);
        }
        equipment.saveAllAndFlush(byId.values());
        events.saveAllAndFlush(saved);
    }

    @Override
    public Map<UUID, Delivered> lockDelivered(Collection<UUID> equipmentIds, LocalDate businessDate) {
        Map<UUID, Equipment> byId = lockRows(equipmentIds);
        List<UUID> invalid = new ArrayList<>();
        List<UUID> later = new ArrayList<>();
        Map<UUID, Delivered> result = new LinkedHashMap<>();
        for (UUID id : equipmentIds) {
            Equipment e = byId.get(id);
            if (e == null || e.status() != EquipmentStatus.DELIVERED) {
                invalid.add(id);
                continue;
            }
            if (e.lastEventDate().isAfter(businessDate)) {
                later.add(id);
            }
            result.put(
                    id,
                    new Delivered(
                            id,
                            e.productId(),
                            e.serialNo(),
                            e.projectId(),
                            e.deliveredPartnerId(),
                            e.ownerType(),
                            e.ownerPartnerId(),
                            e.originType() == OriginType.PRE_CUTOVER_DELIVERY));
        }
        if (!invalid.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.EQUIPMENT_STATE_INVALID, null, "INV-21", Map.of("equipmentIds", invalid));
        }
        if (!later.isEmpty()) {
            throw new BusinessException(ErrorCode.EQUIPMENT_DATE_ORDER, null, "INV-22", Map.of("equipmentIds", later));
        }
        return result;
    }

    @Override
    public void recordExchange(List<Exchanged> exchanges, UUID actorId) {
        Map<UUID, Equipment> byId =
                lockRows(exchanges.stream().map(Exchanged::originalId).toList());
        for (Exchanged exchange : exchanges) {
            byId.get(exchange.originalId()).linkReplacement(exchange.replacementId(), actorId);
        }
        equipment.saveAllAndFlush(byId.values());
        for (Exchanged exchange : exchanges) {
            if (exchange.warrantyStart() == null && exchange.warrantyEnd() == null) {
                warranties.inherit(exchange.originalId(), exchange.replacementId(), actorId);
            } else {
                warranties.inheritWithDates(
                        exchange.originalId(),
                        exchange.replacementId(),
                        exchange.warrantyStart(),
                        exchange.warrantyEnd(),
                        exchange.reason(),
                        actorId);
            }
        }
    }

    @Override
    public void linkSupplierExchange(UUID purchaseDocumentId, List<SupplierExchange> links, UUID actorId) {
        List<UUID> returnedIds =
                links.stream().map(SupplierExchange::returnedId).toList();
        List<UUID> all = new ArrayList<>(returnedIds);
        links.forEach(link -> all.add(link.replacementId()));
        Map<UUID, Equipment> byId = lockRows(all);
        Set<UUID> awaiting = queries.findAwaitingExchange(purchaseDocumentId, returnedIds);
        Set<UUID> seen = new HashSet<>();
        List<UUID> invalid = new ArrayList<>();
        for (SupplierExchange link : links) {
            Equipment returned = byId.get(link.returnedId());
            Equipment replacement = byId.get(link.replacementId());
            if (returned == null
                    || !awaiting.contains(returned.id())
                    || !seen.add(returned.id())
                    || !returned.productId().equals(replacement.productId())) {
                invalid.add(link.returnedId());
            }
        }
        if (!invalid.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.EQUIPMENT_STATE_INVALID,
                    "교환 요청으로 이 발주에 반품하고 아직 대신 받지 않은 같은 제품의 장비만 고를 수 있습니다",
                    "INV-21",
                    Map.of("equipmentIds", invalid));
        }
        List<Equipment> linked = new ArrayList<>();
        for (SupplierExchange link : links) {
            Equipment returned = byId.get(link.returnedId());
            returned.linkReplacement(link.replacementId(), actorId);
            linked.add(returned);
        }
        equipment.saveAllAndFlush(linked);
    }

    @Override
    public void undoExchange(List<Exchanged> exchanges, UUID actorId) {
        Map<UUID, Equipment> byId =
                lockRows(exchanges.stream().map(Exchanged::originalId).toList());
        for (Exchanged exchange : exchanges) {
            byId.get(exchange.originalId()).unlinkReplacement(actorId);
            warranties.removeInherited(exchange.originalId(), exchange.replacementId(), actorId);
        }
        equipment.saveAllAndFlush(byId.values());
    }

    /** 그 위치·재고 상태의 장비 상태({@link EquipmentStatus#at}). 위치 유형을 모르면 자사 창고로 본다. */
    private static EquipmentStatus statusAt(Map<UUID, String> types, UUID locationId, StockCondition condition) {
        return EquipmentStatus.at(types.getOrDefault(locationId, "INTERNAL"), condition);
    }

    /** 재고에 있는 장비 상태 → 재고 상태 ({@link EquipmentStatus#inStock}의 반대). */
    private static StockCondition conditionOf(EquipmentStatus status) {
        return switch (status) {
            case IN_STOCK -> StockCondition.AVAILABLE;
            case INSPECTION -> StockCondition.INSPECTION;
            case DEFECTIVE -> StockCondition.DEFECTIVE;
            case IN_REPAIR -> StockCondition.IN_REPAIR;
            default -> throw new IllegalArgumentException("재고에 있는 상태가 아닙니다: " + status);
        };
    }

    private Map<UUID, Equipment> lockRows(Collection<UUID> ids) {
        return equipment.lockAll(Set.copyOf(ids)).stream()
                .collect(Collectors.toMap(Equipment::id, Function.identity()));
    }
}
