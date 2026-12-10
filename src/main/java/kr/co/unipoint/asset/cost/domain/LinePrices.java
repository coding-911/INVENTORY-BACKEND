package kr.co.unipoint.asset.cost.domain;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 거래 품목 단가 저장소. 구현은 {@code infrastructure/persistence}. */
public interface LinePrices {

    /** 그 품목들의 단가 행을 잠그고(FOR UPDATE) 품목 id로 준다. 단가가 없는 품목은 빠진다. */
    Map<UUID, LinePrice> lockAll(Collection<UUID> tradeLineIds);

    /** 새 단가. 같은 품목의 단가가 먼저 들어갔으면 기본 키 위반으로 실패한다. */
    void insert(LinePrice price, UUID actorId);

    /** {@code price.version()}이 그대로일 때만 고치고 version을 올린다. 고쳤으면 true. */
    boolean update(LinePrice price, UUID actorId);

    void delete(UUID tradeLineId);

    /** 그 품목의 마지막 처리일: 취소되지 않은 입고·출고 원장 행과 직납·납품 회차의 날짜 중 가장 늦은 날. 처리가 없는 품목은 빠진다. */
    Map<UUID, LocalDate> lastFulfilled(Collection<UUID> tradeLineIds);

    /** 문서의 빼지 않은 품목 중 단가가 있는 것과 그 귀속일. 마지막 처리일 기준인데 처리가 없으면 귀속일은 null. */
    List<PricedLine> pricedLines(UUID documentId);

    record PricedLine(UUID tradeLineId, LinePriceBasis basis, LocalDate attributedOn) {}
}
