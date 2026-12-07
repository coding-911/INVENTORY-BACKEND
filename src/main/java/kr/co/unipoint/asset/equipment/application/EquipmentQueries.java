package kr.co.unipoint.asset.equipment.application;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.equipment.domain.EquipmentStatus;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 장비 화면 조회. 구현은 {@code infrastructure/persistence}. */
public interface EquipmentQueries {

    /** 이력({@code events})은 null. 정렬할 수 없는 항목이면 400 {@code VALIDATION_FAILED}. */
    Page<EquipmentView> findPage(EquipmentFilter filter, Pageable pageable);

    /** 이력은 null로 채운다({@link #findEvents}로 따로 읽는다). */
    Optional<EquipmentView> find(UUID id);

    /** 주어진 순서대로. 이력은 null. 없는 id는 결과에 없다. */
    List<EquipmentView> findAll(List<UUID> ids);

    /** 날짜순, 같은 날은 기록 순서. */
    List<EquipmentEventView> findEvents(UUID equipmentId);

    /** 장비 id → 시리얼(미확인이면 null). 없는 id는 결과에 없다. */
    Map<UUID, String> findSerials(Collection<UUID> ids);

    /** 그 제품들·위치들에 재고로 있는 장비(입고·검수 대기·불량·수리 중). 장비 id 순서. */
    List<StockedRow> findStocked(Collection<UUID> productIds, Collection<UUID> locationIds);

    /** 분실 장비 중 그 제품·시리얼인 것. 시리얼 → 장비 id. */
    Map<String, UUID> findLost(UUID productId, Collection<String> serialNos);

    /** 재고로 있는 장비 한 대. */
    record StockedRow(
            UUID id,
            String serialNo,
            UUID productId,
            UUID locationId,
            EquipmentStatus status,
            OwnerType ownerType,
            UUID ownerPartnerId) {}
}
