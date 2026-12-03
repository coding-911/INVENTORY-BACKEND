package kr.co.unipoint.asset.inventory.domain;

import java.util.List;

/** 원장 줄 저장소. 넣기만 한다(INV-01). 구현은 {@code infrastructure/persistence}. */
public interface LedgerEntryRepository {

    /** 묶어서 넣고 바로 DB에 쓴다. 장비 이력이 원장 줄을 가리키므로 이력보다 먼저 써야 한다. */
    <S extends LedgerEntry> List<S> saveAllAndFlush(Iterable<S> entries);
}
