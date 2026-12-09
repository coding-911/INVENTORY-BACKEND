package kr.co.unipoint.asset.inventory.domain;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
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

    /** 뒤 처리. */
    record LaterTransaction(UUID id, String transactionNo, String transactionType) {}
}
