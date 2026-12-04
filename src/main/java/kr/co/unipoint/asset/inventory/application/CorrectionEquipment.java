package kr.co.unipoint.asset.inventory.application;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.SerialEquipments;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.NewEquipment;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.ReversalEvent;
import org.springframework.stereotype.Component;

/**
 * 정정에서 같은 시리얼 장비를 이어 쓴다(재고 원장 처리 규칙 10절 "정정"). 들여온 처리(초기 재고·입고)를 정정하면 원래 장비는 실제로 들어온 것이므로, 다시 기록하는
 * 본문에 같은 제품·시리얼이 있으면 새 장비를 만들지 않고 그 장비를 새 줄에 잇는다. 본문에 없는 장비만 입고 취소로 끝낸다.
 *
 * <p>정정 한 건 동안만 이 스레드에 이어 쓸 장비를 둔다({@link #during}). 들여온 처리는 장비를 {@link #create}로 만든다.
 */
@Component
class CorrectionEquipment {

    private final SerialEquipments equipments;
    private final ThreadLocal<Map<SerialKey, Pending>> pending = new ThreadLocal<>();

    CorrectionEquipment(SerialEquipments equipments) {
        this.equipments = equipments;
    }

    /**
     * {@code work}(다시 기록) 동안 {@code reusable} 장비를 이어 쓸 수 있게 한다. 끝나고 이어 쓰지 않은 장비는 입고 취소로 끝낸다.
     *
     * @param reusable 제품·시리얼 → 원래 장비
     */
    <T> T during(Map<SerialKey, Pending> reusable, UUID actorId, Supplier<T> work) {
        Map<SerialKey, Pending> left = new LinkedHashMap<>(reusable);
        pending.set(left);
        T result;
        try {
            result = work.get();
        } finally {
            pending.remove();
        }
        if (!left.isEmpty()) {
            equipments.recordReversal(
                    left.values().stream().map(Pending::cancel).toList(), actorId);
        }
        return result;
    }

    /**
     * 장비를 만든다. 정정 중이고 같은 제품·시리얼·소유의 원래 장비가 있으면 만들지 않고 그 장비를 쓴다(이력에 제자리 취소를 남긴다). 소유가 다르면 원래 장비를
     * 입고 취소하고 새로 만든다(장비의 소유는 옮기기로 바뀌지 않는다).
     *
     * @return 장비 id. 요청 순서와 같다
     */
    List<UUID> create(List<NewEquipment> requested, UUID actorId) {
        Map<SerialKey, Pending> reusable = pending.get();
        if (reusable == null || reusable.isEmpty()) {
            return equipments.create(requested, actorId);
        }
        UUID[] ids = new UUID[requested.size()];
        List<NewEquipment> fresh = new ArrayList<>();
        List<Integer> freshAt = new ArrayList<>();
        List<ReversalEvent> done = new ArrayList<>();
        for (int i = 0; i < requested.size(); i++) {
            NewEquipment e = requested.get(i);
            Pending p = e.serialNo() == null ? null : reusable.remove(new SerialKey(e.productId(), e.serialNo()));
            if (p != null && p.sameOwner(e)) {
                ids[i] = p.equipmentId();
                done.add(p.inPlace());
            } else {
                if (p != null) {
                    done.add(p.cancel());
                }
                fresh.add(e);
                freshAt.add(i);
            }
        }
        if (!done.isEmpty()) {
            equipments.recordReversal(done, actorId);
        }
        if (!fresh.isEmpty()) {
            List<UUID> created = equipments.create(fresh, actorId);
            for (int i = 0; i < created.size(); i++) {
                ids[freshAt.get(i)] = created.get(i);
            }
        }
        return List.of(ids);
    }

    record SerialKey(UUID productId, String serialNo) {}

    /**
     * 정정으로 취소한 들여온 장비.
     *
     * @param inPlace 이어 쓸 때 남기는 취소 이력(제자리)
     * @param cancel 이어 쓰지 않을 때의 입고 취소
     */
    record Pending(
            UUID equipmentId, OwnerType ownerType, UUID ownerPartnerId, ReversalEvent inPlace, ReversalEvent cancel) {

        boolean sameOwner(NewEquipment e) {
            return ownerType == e.ownerType() && Objects.equals(ownerPartnerId, e.ownerPartnerId());
        }
    }
}
