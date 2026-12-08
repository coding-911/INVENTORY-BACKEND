package kr.co.unipoint.asset.allocation.domain;

import java.util.List;
import java.util.UUID;

/** 배정 이력 저장소. 구현은 {@code infrastructure/persistence}. 저장 뒤 같은 트랜잭션의 조회 SQL이 읽으므로 바로 내보낸다. */
public interface AllocationEventRepository {

    <S extends AllocationEvent> List<S> saveAllAndFlush(Iterable<S> events);

    <S extends AllocationEvent> S saveAndFlush(S event);

    /** 그 재고 처리 묶음이 만든 이 동작의 이력. 오래된 것부터. */
    List<AllocationEvent> findByTransactionIdAndActionOrderByActedAtAscIdAsc(
            UUID transactionId, AllocationAction action);
}
