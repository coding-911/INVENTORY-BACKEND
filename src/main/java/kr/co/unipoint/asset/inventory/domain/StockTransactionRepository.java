package kr.co.unipoint.asset.inventory.domain;

/** 처리 묶음 저장소. 구현은 {@code infrastructure/persistence}. */
public interface StockTransactionRepository {

    StockTransaction save(StockTransaction transaction);

    /** 처리 번호에 쓸 다음 번호(시퀀스 {@code sq_stock_transactions_no}). 동시에 받아도 겹치지 않는다. */
    long nextNumber();
}
