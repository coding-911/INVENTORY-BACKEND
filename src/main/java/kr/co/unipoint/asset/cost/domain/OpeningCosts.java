package kr.co.unipoint.asset.cost.domain;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/** 초기 재고·발주 없이 입고 단가 저장소. 구현은 {@code infrastructure/persistence}. */
public interface OpeningCosts {

    /**
     * 단가를 넣을 수 있는 원장 행의 업무 날짜(초기 재고는 기준일, 발주 없이 입고는 입고일)를 원장 행 id로 준다: 처리 묶음이 그 종류로 반영됐고(확정), 자사 소유 +
     * 들어온 줄이며, 취소(역분개)되지 않은 행. 처리 묶음을 공유 잠금해 그동안 취소되지 않게 한다. 아닌 행은 빠진다.
     */
    Map<UUID, LocalDate> lockEntries(OpeningCostKind kind, Collection<UUID> ledgerEntryIds);

    /** 그 원장 행들의 단가 행을 잠그고(FOR UPDATE) 원장 행 id로 준다. 단가가 없는 행은 빠진다. */
    Map<UUID, OpeningCost> lockAll(Collection<UUID> ledgerEntryIds);

    /** 새 단가. 같은 원장 행의 단가가 먼저 들어갔으면 기본 키 위반으로 실패한다. */
    void insert(OpeningCost cost, UUID actorId);

    /** {@code cost.version()}이 그대로일 때만 고치고 version을 올린다. 고쳤으면 true. */
    boolean update(OpeningCost cost, UUID actorId);

    void delete(UUID ledgerEntryId);
}
