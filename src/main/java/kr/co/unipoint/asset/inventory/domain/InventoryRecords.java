package kr.co.unipoint.asset.inventory.domain;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.OwnedProduct;
import kr.co.unipoint.asset.inventory.domain.StockPosting.DailyDelta;

/** 처리 검사가 읽는 inventory 기록(마감·실사·원장·기준일). 구현은 {@code infrastructure/persistence}. */
public interface InventoryRecords {

    /** 마감된 달이 하나라도 있는지. 있으면 초기 재고를 넣을 수 없고 기준일을 바꿀 수 없다(INV-58). */
    boolean anyClosed();

    /** 초기 재고 처리가 하나라도 있는지. 있으면 기준일을 바꿀 수 없다(INV-58). */
    boolean anyOpening();

    /**
     * 기준일 행을 공유 잠금(FOR SHARE)하고 기준일을 준다. 초기 재고를 넣는 동안 기준일이 바뀌지 않는다. 아직 정하지 않았으면 빈 값.
     */
    Optional<LocalDate> lockCutoverDate();

    /** 이 재고 키들을 범위에 넣은 진행 중(IN_PROGRESS·REVIEW) 실사의 번호 (INV-48). 없으면 빈 목록. */
    List<String> countingNumbers(Collection<StockKey> keys);

    /** 키마다 {@code after}보다 뒤 날짜의 원장 수량 합(날짜 오름차순). 지난 날짜 처리 검사(INV-14)에 쓴다. 기록이 없는 키는 결과에 없다. */
    Map<StockKey, List<DailyDelta>> laterDeltas(Collection<StockKey> keys, LocalDate after);

    /**
     * 이 묶음 뒤에 같은 장비를 움직인 다른 묶음 중 아직 효력이 있는 것(취소 줄이 아니고 취소되지 않은 줄이 있는 묶음). 있으면 이 묶음의 그 장비 줄을 취소할 수
     * 없다(INV-12, 재고 원장 처리 규칙 10절 "뒤에서부터 취소"). 처리 번호 순서.
     */
    List<LaterTransaction> laterEquipmentTransactions(UUID transactionId, Collection<UUID> equipmentIds);

    /**
     * 재고 부족 오류에 붙일 제품·위치 이름({@code itemCode}·{@code productName}·{@code locationCode}·{@code locationName}). 어느
     * 재고가 모자란지 사람이 알아보게 한다. 없는 키는 빼고 준다.
     */
    Map<String, Object> stockKeyLabels(UUID productId, UUID locationId);

    /** 출고 묶음에서 그 제품을 내보낸 줄의 소유(겹침 없이). 고객 반품이 같은 소유로 돌려받는다. */
    List<OwnedProduct> issuedOwners(UUID transactionId, UUID productId);

    /**
     * 매입·선발주 품목마다 창고에 들어와 남은 수량: 그 품목을 적은 원장 줄(입고·공급사 반품·오류 조정과 그 취소)의 수량 합. 공급사 반품 한도에 쓴다. 기록이 없는
     * 품목은 결과에 없다.
     */
    Map<UUID, Integer> receivedByTradeLine(Collection<UUID> tradeLineIds);

    /**
     * 발주 외 입고 묶음에서 제품마다 돌려보낼 수 있는 수량: 그 묶음의 원장 줄과 그 취소의 합 + 그 묶음을 출처로 한 공급사 반품 줄과 그 취소의 합. 기록이 없는 제품은
     * 결과에 없다.
     */
    Map<UUID, Integer> returnableFromUnplanned(UUID transactionId, Collection<UUID> productIds);

    /**
     * 주어진 장비 중 그 품목(또는 그 묶음)의 취소되지 않은 원장 줄(+)로 들어온 장비. 공급사 반품에서 다른 입고로 들어온 장비를 막는다.
     *
     * @param tradeLineId 매입 품목. null이면 {@code transactionId}로 본다
     * @param transactionId 발주 외 입고 묶음
     */
    Set<UUID> equipmentReceivedBy(Collection<UUID> equipmentIds, UUID tradeLineId, UUID transactionId);

    /** 뒤 처리. */
    record LaterTransaction(UUID id, String transactionNo, String transactionType) {}
}
