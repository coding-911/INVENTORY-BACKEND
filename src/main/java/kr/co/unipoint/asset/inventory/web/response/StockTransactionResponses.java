package kr.co.unipoint.asset.inventory.web.response;

import java.util.UUID;

/** {@code InventoryCommands}로 만든 처리 묶음을 응답 객체 {@code StockTransaction}(줄 포함)으로 읽는다. 업무 모듈 API가 처리 묶음을 돌려줄 때 쓴다. */
public interface StockTransactionResponses {

    /** 없으면 404. */
    StockTransactionResponse find(UUID transactionId);
}
