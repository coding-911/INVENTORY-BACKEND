package kr.co.unipoint.asset.inventory.api;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 시리얼 제품의 장비 쪽 일 (docs/dev/directory-structure.md 5절 규칙 7). 원장은 inventory가 쓰고 장비는 equipment가 가지므로, inventory가 이
 * 인터페이스를 부르고 equipment가 구현한다. 한 처리 안에서 장비 → 원장 줄 → 장비 이력 순서로 저장한다(원장 줄이 장비를, 이력이 원장 줄을 가리킨다).
 *
 * <p>모두 호출하는 쪽 트랜잭션 안에서 부른다. 막히면 예외를 던지고 처리 전체가 저장되지 않는다(INV-07).
 */
public interface SerialEquipments {

    /**
     * 장비를 새로 만든다(이력은 {@link #recordLedger}에서). 시리얼이 없으면 미확인(UNKNOWN)으로 만든다. 같은 제품에 이미 있거나 요청 안에서 겹치는 시리얼이면
     * 400 {@code SERIAL_DUPLICATE}({@code details.serialNos}).
     *
     * @return 만든 장비 id. 요청 순서와 같다
     */
    List<UUID> create(List<NewEquipment> equipment, UUID actorId);

    /**
     * 옮기거나 내보낼 장비를 잠그고 지금 그 재고 자리에 있는지 본다. 없거나 다른 제품·위치·상태·소유면 400 {@code EQUIPMENT_STATE_INVALID}({@code
     * details.equipmentIds}, INV-21), 마지막 처리일이 처리 날짜보다 뒤면 400 {@code EQUIPMENT_DATE_ORDER}(INV-22).
     *
     * @return 장비 id → 시리얼(미확인이면 null)
     */
    Map<UUID, String> lockAt(Collection<EquipmentAt> expected, LocalDate businessDate);

    /**
     * 원장 줄을 저장한 뒤 부른다. 장비를 줄의 위치·상태로 옮기고 마지막 처리일을 바꾸고 이력을 남긴다. 장비 상태는 위치 유형을 따른다: 대여처는 대여 중, 고객사
     * 현장은 임시 설치, 자사 창고·수리처는 재고 상태.
     */
    void recordLedger(List<LedgerEvent> events, UUID actorId);

    /** 고객사 현장에 임시 설치한 장비에 프로젝트를 적는다(INV-40). {@link #recordLedger}로 현장에 옮긴 뒤 부른다. 현장을 떠나면 프로젝트가 비워진다. */
    void recordTempInstall(Collection<UUID> equipmentIds, UUID projectId, UUID actorId);

    /**
     * 출고 원장 줄을 저장한 뒤 부른다. 장비를 납품 완료로 바꾸고 재고 자리를 비우고 납품처·프로젝트·마지막 처리일을 적고 이력을 남긴다. 장비는 {@link #lockAt}으로
     * 먼저 본다.
     */
    void recordDelivery(List<DeliveryEvent> events, UUID actorId);

    /** 장비 행을 잠근다(FOR UPDATE). 처리 취소가 현재 재고 행을 잠근 뒤 부른다. */
    void lock(Collection<UUID> equipmentIds);

    /**
     * 취소 원장 줄을 저장한 뒤 부른다. 장비를 원래 처리 전 자리로 되돌리고 이력을 남긴다. 되돌릴 자리가 없으면(들여온 처리의 취소) 입고 취소로 끝낸다. 납품
     * 완료였으면 납품처·프로젝트를 비운다.
     */
    void recordReversal(List<ReversalEvent> events, UUID actorId);

    /** 기준일 이전 납품 장비가 하나라도 있는지. 있으면 기준일을 바꿀 수 없다(INV-58). */
    boolean hasPreCutoverDelivery();

    /** 장비 id → 시리얼(미확인이면 null). 처리 상세의 줄에 보인다. 없는 id는 결과에 없다. */
    Map<UUID, String> serialsOf(Collection<UUID> equipmentIds);

    /** 장비 id → 지금 자리. 재고(입고·검수 대기·불량·수리 중)에 없으면 {@code place}가 null. 잠그지 않는다. 없는 id는 결과에 없다. */
    Map<UUID, Stocked> placesOf(Collection<UUID> equipmentIds);

    /** 지금 그 재고 자리에 있는 장비. 실사의 장부 시리얼과 미확인 장비 수에 쓴다. 장비 id 순서. */
    List<Stocked> stockedAt(Collection<Place> places);

    /**
     * 그 제품·시리얼의 장비(입고 취소된 것 빼고). 시리얼 → 장비. 실사에서 실물에만 있는 시리얼이 이미 있는 장비인지 볼 때 쓴다(재고 원장 처리 규칙 12.2·12.3).
     */
    Map<String, Known> bySerial(UUID productId, Collection<String> serialNos);

    /**
     * 재고 조정(−1) 원장 줄을 저장한 뒤 부른다. 장비를 분실(실제로 들어오지 않았으면 입고 취소)로 바꾸고 재고 자리를 비우고 이력을 남긴다. 장비는 {@link #lockAt}으로
     * 먼저 본다.
     */
    void recordRemoval(List<RemovalEvent> events, UUID actorId);

    /**
     * 수리 받기에서 다른 시리얼로 돌아온 장비(재고 원장 처리 규칙 5.4). 원래 장비를 교체됨으로 끝내고(재고 자리를 비움) 새 장비와 잇고({@code
     * replaced_by_equipment_id}), 원래 장비의 보증이 있으면 새 장비로 승계한다({@code inherited_from_equipment_id}). 새 장비는 {@link #create}와
     * {@link #recordLedger}로 먼저 만들고, 원래 장비는 {@link #lockAt}으로 먼저 본다. 원장 줄을 저장한 뒤 부른다.
     */
    void recordReplacement(List<Replacement> replacements, UUID actorId);

    /** 폐기 원장 줄(−1)을 저장한 뒤 부른다. 장비를 폐기로 끝내고 재고 자리를 비우고 이력을 남긴다. 장비는 {@link #lockAt}으로 먼저 본다. */
    void recordDisposal(List<EndEvent> events, UUID actorId);

    /** 공급사 반품 원장 줄(−1)을 저장한 뒤 부른다. 장비를 공급사 반품으로 끝내고 재고 자리를 비우고 이력을 남긴다. 장비는 {@link #lockAt}으로 먼저 본다. */
    void recordSupplierReturn(List<EndEvent> events, UUID actorId);

    /** 대차 정산으로 업체에 넘긴 원장 줄(−1)을 저장한 뒤 부른다. 장비를 타사로 이전으로 끝내고 재고 자리를 비우고 이력을 남긴다. 장비는 {@link #lockAt}으로 먼저 본다. */
    void recordTransferOut(List<EndEvent> events, UUID actorId);

    /**
     * 고객에게서 돌려받을 장비(고객 반품·교체 회수)를 잠그고 지금 납품 완료인지 본다. 없거나 납품 완료가 아니면 400 {@code EQUIPMENT_STATE_INVALID}({@code
     * details.equipmentIds}, INV-21), 마지막 처리일이 처리 날짜보다 뒤면 400 {@code EQUIPMENT_DATE_ORDER}(INV-22). 돌아오면 {@link
     * #recordLedger}로 재고 자리에 넣는다(납품처·프로젝트는 비운다).
     *
     * @return 장비 id → 납품 정보. 요청 순서와 같다
     */
    Map<UUID, Delivered> lockDelivered(Collection<UUID> equipmentIds, LocalDate businessDate);

    /**
     * 교체해 주기(재고 원장 처리 규칙 5.5). 회수한 원래 장비를 대체 장비와 잇고({@code replaced_by_equipment_id}), 대체 장비의 보증을 정한다: 기간을 받지
     * 않으면 원래 장비의 보증을 승계하고, 받으면 그 기간으로 만들고 보증 변경 이력에 남긴다. 원장 줄과 장비 이동({@link #recordLedger}·{@link
     * #recordDelivery})을 저장한 뒤 부른다.
     */
    void recordExchange(List<Exchanged> exchanges, UUID actorId);

    /**
     * 공급사 교환(EQ11). 교환 요청으로 이 매입 문서에 반품한 장비를 대신 받은 새 장비와 잇는다({@code replaced_by_equipment_id}). 반품 장비가 그 문서에
     * 교환 요청으로 반품되지 않았거나, 이미 다른 장비와 이어졌거나, 제품이 다르거나, 요청 안에서 겹치면 400 {@code EQUIPMENT_STATE_INVALID}({@code
     * details.equipmentIds}). 보증은 건드리지 않는다(공급사가 새 보증을 준다). 입고 취소·반품 취소로 끊긴다. 새 장비를 만든 뒤 부른다.
     */
    void linkSupplierExchange(UUID purchaseDocumentId, List<SupplierExchange> links, UUID actorId);

    /**
     * @param returnedId 교환 요청으로 반품한 장비
     * @param replacementId 대신 받은 새 장비
     */
    record SupplierExchange(UUID returnedId, UUID replacementId) {}

    /** 교체해 주기 취소. 원래 장비와 대체 장비의 연결을 끊고 대체 장비가 승계한 보증을 지운다. 장비 자리는 취소 원장 줄로 되돌린다. */
    void undoExchange(List<Exchanged> exchanges, UUID actorId);

    /**
     * 납품 완료 장비.
     *
     * @param serialNo 미확인이면 null
     * @param customerId 납품처
     * @param preCutover 기준일 이전 납품 장비(납품 기록 없음)
     */
    record Delivered(
            UUID equipmentId,
            UUID productId,
            String serialNo,
            UUID projectId,
            UUID customerId,
            OwnerType ownerType,
            UUID ownerPartnerId,
            boolean preCutover) {}

    /**
     * 교체해 주기 한 건.
     *
     * @param warrantyStart 정한 보증 시작일. 시작·만료일이 모두 null이면 원래 장비의 보증을 승계한다
     * @param reason 보증을 정한 사유(보증 변경 이력)
     */
    record Exchanged(
            UUID originalId, UUID replacementId, LocalDate warrantyStart, LocalDate warrantyEnd, String reason) {}

    /**
     * 다른 장비로 바뀐 장비.
     *
     * @param ledgerEntryId 원래 장비가 나간(−1) 원장 줄
     */
    record Replacement(
            UUID equipmentId,
            UUID newEquipmentId,
            String eventType,
            LocalDate businessDate,
            UUID ledgerEntryId,
            String note) {}

    /**
     * 재고에서 나가 끝나는 장비.
     *
     * @param ledgerEntryId 장비가 나간(−1) 원장 줄
     */
    record EndEvent(UUID equipmentId, String eventType, LocalDate businessDate, UUID ledgerEntryId, String note) {}

    /**
     * 시리얼로 찾은 장비.
     *
     * @param lost 분실(LOST)이면 true
     * @param place 재고(입고·검수 대기·불량·수리 중)에 있으면 그 자리, 아니면 null(분실·납품·대여 등)
     */
    record Known(UUID equipmentId, boolean lost, Place place, OwnerType ownerType, UUID ownerPartnerId) {}

    /**
     * 새 장비.
     *
     * @param serialNo 시리얼. null이면 미확인
     * @param businessDate 처리 날짜. 장비의 마지막 처리일이 된다
     */
    record NewEquipment(
            UUID productId,
            String serialNo,
            UUID locationId,
            StockCondition stockCondition,
            OwnerType ownerType,
            UUID ownerPartnerId,
            LocalDate businessDate) {}

    /** 재고 자리(재고 키). */
    record Place(
            UUID productId, UUID locationId, StockCondition stockCondition, OwnerType ownerType, UUID ownerPartnerId) {}

    /**
     * 재고 자리에 있는 장비.
     *
     * @param serialNo 미확인 장비면 null
     */
    record Stocked(UUID equipmentId, String serialNo, Place place) {}

    /**
     * 재고 조정으로 재고에서 뺀 장비.
     *
     * @param ledgerEntryId 장비가 나간(−1) 원장 줄
     * @param neverReceived 실제로 들어오지 않았던 장비면 true(입고 취소로 끝냄, #62), 아니면 분실
     */
    record RemovalEvent(
            UUID equipmentId,
            String eventType,
            LocalDate businessDate,
            UUID ledgerEntryId,
            String note,
            boolean neverReceived) {}

    /** 장비가 있어야 할 재고 자리. */
    record EquipmentAt(
            UUID equipmentId,
            UUID productId,
            UUID locationId,
            StockCondition stockCondition,
            OwnerType ownerType,
            UUID ownerPartnerId) {}

    /**
     * 원장 줄 하나에 따른 장비 이력.
     *
     * @param eventType 처리 유형(예: {@code OPENING}, {@code TRANSFER})
     * @param ledgerEntryId 장비가 도착한 쪽 원장 줄
     * @param toOwnerType 소유가 바뀌면(대차 매입 전환) 새 소유. 그대로면 null
     * @param toOwnerPartnerId 새 소유가 타사면 그 업체
     */
    record LedgerEvent(
            UUID equipmentId,
            String eventType,
            LocalDate businessDate,
            UUID toLocationId,
            StockCondition toCondition,
            UUID ledgerEntryId,
            String note,
            OwnerType toOwnerType,
            UUID toOwnerPartnerId) {

        public LedgerEvent(
                UUID equipmentId,
                String eventType,
                LocalDate businessDate,
                UUID toLocationId,
                StockCondition toCondition,
                UUID ledgerEntryId,
                String note) {
            this(equipmentId, eventType, businessDate, toLocationId, toCondition, ledgerEntryId, note, null, null);
        }
    }

    /**
     * 취소 원장 줄에 따른 장비 되돌리기.
     *
     * @param toLocationId 되돌아갈 위치. null이면 입고 취소로 끝낸다
     * @param toCondition 되돌아갈 재고 상태. {@code toLocationId}가 null이면 null
     * @param ledgerEntryId 이 장비의 취소 원장 줄(되돌아간 쪽, 없으면 나간 쪽)
     * @param toOwnerType 되돌아갈 소유(나간 줄의 소유). 입고 취소면 null
     * @param toOwnerPartnerId 되돌아갈 소유가 타사면 그 업체
     */
    record ReversalEvent(
            UUID equipmentId,
            LocalDate businessDate,
            UUID toLocationId,
            StockCondition toCondition,
            UUID ledgerEntryId,
            String note,
            OwnerType toOwnerType,
            UUID toOwnerPartnerId) {

        public ReversalEvent(
                UUID equipmentId,
                LocalDate businessDate,
                UUID toLocationId,
                StockCondition toCondition,
                UUID ledgerEntryId,
                String note) {
            this(equipmentId, businessDate, toLocationId, toCondition, ledgerEntryId, note, null, null);
        }
    }

    /**
     * 출고 원장 줄 하나에 따른 장비 납품.
     *
     * @param eventType 처리 유형(예: {@code ISSUE})
     * @param ledgerEntryId 장비가 나간 원장 줄
     */
    record DeliveryEvent(
            UUID equipmentId,
            String eventType,
            LocalDate businessDate,
            UUID projectId,
            UUID deliveredPartnerId,
            UUID ledgerEntryId,
            String note) {}
}
