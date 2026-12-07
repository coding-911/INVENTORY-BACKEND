package kr.co.unipoint.asset.inventory.domain;

import java.util.Optional;
import java.util.UUID;

/** 실사 머리 저장소. 구현은 {@code infrastructure/persistence}. */
public interface StockCountRepository {

    StockCount save(StockCount count);

    /** 바꾼 실사를 바로 DB에 쓴다. 같은 트랜잭션의 JdbcClient 조회·실사 잠금 검사가 바뀐 단계를 보게 한다. */
    StockCount saveAndFlush(StockCount count);

    /** 실사 행을 잠그고(FOR UPDATE) 준다. 같은 실사의 입력·제출·승인·취소가 차례로 처리된다. */
    Optional<StockCount> findForUpdate(UUID id);

    /** 실사 번호에 쓸 다음 번호(시퀀스 {@code sq_stock_counts_no}). */
    long nextNumber();
}
