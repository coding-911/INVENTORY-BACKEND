package kr.co.unipoint.asset.inventory.domain;

import java.util.Optional;
import java.util.UUID;

/** 처리 묶음 저장소. 구현은 {@code infrastructure/persistence}. */
public interface StockTransactionRepository {

    StockTransaction save(StockTransaction transaction);

    /** 바꾼 묶음을 바로 DB에 쓴다. 같은 트랜잭션에서 곧바로 조회(JdbcClient)하는 경우에 쓴다. */
    StockTransaction saveAndFlush(StockTransaction transaction);

    /** 묶음 행을 잠그고(FOR UPDATE) 준다. 같은 묶음의 취소가 동시에 오면 차례로 처리한다. */
    Optional<StockTransaction> findForUpdate(UUID id);

    /** 처리 번호에 쓸 다음 번호(시퀀스 {@code sq_stock_transactions_no}). 동시에 받아도 겹치지 않는다. */
    long nextNumber();
}
