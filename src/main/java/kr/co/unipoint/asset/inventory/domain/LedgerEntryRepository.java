package kr.co.unipoint.asset.inventory.domain;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** 원장 줄 저장소. 넣기만 한다(INV-01). 구현은 {@code infrastructure/persistence}. */
public interface LedgerEntryRepository {

    /** 묶어서 넣고 바로 DB에 쓴다. 장비 이력이 원장 줄을 가리키므로 이력보다 먼저 써야 한다. */
    <S extends LedgerEntry> List<S> saveAllAndFlush(Iterable<S> entries);

    /** 묶음의 줄을 줄 번호 순서로. */
    List<LedgerEntry> findByTransactionIdOrderByLineNo(UUID transactionId);

    /** 이 줄들을 취소한 줄. */
    List<LedgerEntry> findByReversalOfEntryIdIn(Collection<UUID> entryIds);
}
