package kr.co.unipoint.asset.inventory.web;

import java.util.UUID;
import kr.co.unipoint.asset.inventory.application.StockQueryService;
import kr.co.unipoint.asset.inventory.web.response.InventoryResponseMapper;
import kr.co.unipoint.asset.inventory.web.response.StockTransactionResponse;
import kr.co.unipoint.asset.inventory.web.response.StockTransactionResponses;
import org.springframework.stereotype.Component;

/** {@link StockTransactionResponses} 구현. 처리 묶음 상세 API와 같은 응답이다. */
@Component
class InventoryStockTransactionResponses implements StockTransactionResponses {

    private final StockQueryService queryService;
    private final InventoryResponseMapper mapper;

    InventoryStockTransactionResponses(StockQueryService queryService, InventoryResponseMapper mapper) {
        this.queryService = queryService;
        this.mapper = mapper;
    }

    @Override
    public StockTransactionResponse find(UUID transactionId) {
        return mapper.toResponse(queryService.transaction(transactionId));
    }
}
