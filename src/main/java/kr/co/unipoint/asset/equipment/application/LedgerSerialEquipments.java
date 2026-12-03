package kr.co.unipoint.asset.equipment.application;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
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
import kr.co.unipoint.asset.inventory.api.SerialEquipments;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

/** inventory가 부르는 시리얼 장비 쪽 일의 구현. 순서와 오류는 {@link SerialEquipments}를 본다. */
@Component
class LedgerSerialEquipments implements SerialEquipments {

    private static final String SERIAL_UNIQUE = "ux_equipment_product_serial";

    private final EquipmentRepository equipment;
    private final EquipmentEventRepository events;
    private final EquipmentQueries queries;

    LedgerSerialEquipments(EquipmentRepository equipment, EquipmentEventRepository events, EquipmentQueries queries) {
        this.equipment = equipment;
        this.events = events;
        this.queries = queries;
    }

    @Override
    public List<UUID> create(List<NewEquipment> requested, UUID actorId) {
        checkSerials(requested);
        List<Equipment> created = requested.stream()
                .map(e -> Equipment.inStock(
                        e.productId(),
                        e.serialNo(),
                        e.locationId(),
                        EquipmentStatus.inStock(e.stockCondition()),
                        e.ownerType(),
                        e.ownerPartnerId(),
                        e.businessDate(),
                        actorId))
                .toList();
        try {
            return equipment.saveAllAndFlush(created).stream()
                    .map(Equipment::id)
                    .toList();
        } catch (DataIntegrityViolationException e) {
            // 미리 본 뒤 다른 요청이 같은 시리얼을 먼저 넣은 경우
            if (String.valueOf(e.getMostSpecificCause().getMessage()).contains(SERIAL_UNIQUE)) {
                throw new BusinessException(ErrorCode.SERIAL_DUPLICATE, null, "INV-17", null);
            }
            throw e;
        }
    }

    /** 요청 안에서 겹치거나 같은 제품에 이미 있는 시리얼이면 {@code SERIAL_DUPLICATE}. */
    private void checkSerials(List<NewEquipment> requested) {
        Set<ProductSerial> seen = new HashSet<>();
        Set<String> duplicates = new LinkedHashSet<>();
        for (NewEquipment e : requested) {
            if (e.serialNo() != null && !seen.add(new ProductSerial(e.productId(), e.serialNo()))) {
                duplicates.add(e.serialNo());
            }
        }
        if (duplicates.isEmpty() && !seen.isEmpty()) {
            List<ProductSerial> existing = equipment.existingSerials(
                    seen.stream().map(ProductSerial::productId).collect(Collectors.toSet()),
                    seen.stream().map(ProductSerial::serialNo).collect(Collectors.toSet()));
            existing.stream()
                    .filter(seen::contains)
                    .map(ProductSerial::serialNo)
                    .forEach(duplicates::add);
        }
        if (!duplicates.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.SERIAL_DUPLICATE, null, "INV-17", Map.of("serialNos", List.copyOf(duplicates)));
        }
    }

    @Override
    public Map<UUID, String> lockAt(Collection<EquipmentAt> expected, LocalDate businessDate) {
        Map<UUID, Equipment> byId =
                lock(expected.stream().map(EquipmentAt::equipmentId).toList());
        List<UUID> invalid = new ArrayList<>();
        List<UUID> later = new ArrayList<>();
        Map<UUID, String> serials = new HashMap<>();
        for (EquipmentAt at : expected) {
            Equipment e = byId.get(at.equipmentId());
            if (e == null
                    || !e.productId().equals(at.productId())
                    || !Objects.equals(e.currentLocationId(), at.locationId())
                    || e.status() != EquipmentStatus.inStock(at.stockCondition())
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
        Map<UUID, Equipment> byId = lock(ids);
        Set<UUID> withHistory = events.equipmentWithEvents(ids);
        List<EquipmentEvent> saved = new ArrayList<>();
        for (LedgerEvent event : ledgerEvents) {
            Equipment e = byId.get(event.equipmentId());
            boolean created = !withHistory.contains(e.id());
            EquipmentStatus to = EquipmentStatus.inStock(event.toCondition());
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
            }
        }
        equipment.saveAllAndFlush(byId.values());
        events.saveAllAndFlush(saved);
    }

    @Override
    public boolean hasPreCutoverDelivery() {
        return equipment.existsByOriginType(OriginType.PRE_CUTOVER_DELIVERY);
    }

    @Override
    public Map<UUID, String> serialsOf(Collection<UUID> equipmentIds) {
        return queries.findSerials(equipmentIds);
    }

    private Map<UUID, Equipment> lock(Collection<UUID> ids) {
        return equipment.lockAll(Set.copyOf(ids)).stream()
                .collect(Collectors.toMap(Equipment::id, Function.identity()));
    }
}
