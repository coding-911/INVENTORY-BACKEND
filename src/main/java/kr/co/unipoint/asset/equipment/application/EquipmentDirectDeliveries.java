package kr.co.unipoint.asset.equipment.application;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.equipment.api.DirectDeliveries;
import kr.co.unipoint.asset.equipment.domain.Equipment;
import kr.co.unipoint.asset.equipment.domain.EquipmentEvent;
import kr.co.unipoint.asset.equipment.domain.EquipmentEventRepository;
import kr.co.unipoint.asset.equipment.domain.EquipmentRepository;
import kr.co.unipoint.asset.equipment.domain.EquipmentStatus;
import kr.co.unipoint.asset.equipment.domain.ProductSerial;
import org.springframework.stereotype.Component;

/** {@link DirectDeliveries} 구현. */
@Component
class EquipmentDirectDeliveries implements DirectDeliveries {

    private final EquipmentRepository equipment;
    private final EquipmentEventRepository events;
    private final SerialDuplicates serials;

    EquipmentDirectDeliveries(
            EquipmentRepository equipment, EquipmentEventRepository events, SerialDuplicates serials) {
        this.equipment = equipment;
        this.events = events;
        this.serials = serials;
    }

    @Override
    public List<UUID> deliver(List<DirectSerial> requested, Delivered delivered, UUID actorId) {
        if (requested.isEmpty()) {
            return List.of();
        }
        serials.check(requested.stream()
                .map(s -> new ProductSerial(s.productId(), blankToNull(s.serialNo())))
                .toList());
        List<Equipment> created = requested.stream()
                .map(s -> Equipment.directDelivery(
                        s.productId(),
                        blankToNull(s.serialNo()),
                        s.lenderId(),
                        delivered.customerId(),
                        delivered.projectId(),
                        delivered.deliveryDate(),
                        actorId))
                .toList();
        List<Equipment> saved = serials.save(() -> equipment.saveAllAndFlush(created));
        events.saveAllAndFlush(saved.stream()
                .map(e -> EquipmentEvent.directDelivery(
                        e.id(), false, delivered.deliveryDate(), delivered.deliveryId(), null, actorId))
                .toList());
        return saved.stream().map(Equipment::id).toList();
    }

    @Override
    public void cancel(
            Collection<UUID> equipmentIds, LocalDate businessDate, UUID deliveryId, String reason, UUID actorId) {
        if (equipmentIds.isEmpty()) {
            return;
        }
        List<Equipment> locked = equipment.lockAll(equipmentIds);
        List<UUID> changed = locked.stream()
                .filter(e -> e.status() != EquipmentStatus.DELIVERED)
                .map(Equipment::id)
                .toList();
        if (!changed.isEmpty() || locked.size() != equipmentIds.size()) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("reason", "EQUIPMENT_CHANGED");
            details.put("equipmentIds", changed);
            throw new BusinessException(
                    ErrorCode.REVERSAL_NOT_ALLOWED, "직납한 뒤 상태가 바뀐 장비가 있어 취소할 수 없습니다", null, details);
        }
        List<EquipmentEvent> history = new ArrayList<>();
        for (Equipment e : locked) {
            e.cancelDirectDelivery(businessDate, actorId);
            history.add(EquipmentEvent.directDelivery(e.id(), true, businessDate, deliveryId, reason, actorId));
        }
        equipment.saveAllAndFlush(locked);
        events.saveAllAndFlush(history);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
