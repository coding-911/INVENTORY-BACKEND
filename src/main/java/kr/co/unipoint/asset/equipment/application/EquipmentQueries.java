package kr.co.unipoint.asset.equipment.application;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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

    /** 장비 id → 취소되지 않은 처리(납품 포함) 중 마지막 날짜. 그런 처리가 없는 장비는 결과에 없다. */
    Map<UUID, LocalDate> findLastEventDates(Collection<UUID> ids);

    /** 위치 id → 위치 유형. 장비 상태가 위치 유형을 따른다(대여처·고객사 현장). 없는 id는 결과에 없다. */
    Map<UUID, String> findLocationTypes(Collection<UUID> locationIds);

    /** 이 중 교환 요청으로 이 매입 문서에 반품했고(취소 안 됨) 아직 대체 장비와 잇지 않은 장비(EQ11). */
    Set<UUID> findAwaitingExchange(UUID purchaseDocumentId, Collection<UUID> equipmentIds);

    /** 그 제품들·위치들에 재고로 있는 장비(입고·검수 대기·불량·수리 중). 장비 id 순서. */
    List<StockedRow> findStocked(Collection<UUID> productIds, Collection<UUID> locationIds);

    /** 그 장비들의 상태·자리·소유. 없는 id는 결과에 없다. */
    List<StockedRow> findRows(Collection<UUID> ids);

    /** 그 제품·시리얼의 장비(입고 취소된 것 빼고). 재고에 없으면 위치가 비어 있을 수 있다. */
    List<StockedRow> findBySerial(UUID productId, Collection<String> serialNos);

    /** 장비 한 대의 상태·자리·소유. */
    record StockedRow(
            UUID id,
            String serialNo,
            UUID productId,
            UUID locationId,
            EquipmentStatus status,
            OwnerType ownerType,
            UUID ownerPartnerId) {}
}
