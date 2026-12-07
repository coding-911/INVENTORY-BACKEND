package kr.co.unipoint.asset.inventory.web.response;

import kr.co.unipoint.asset.common.api.CommonMapperConfig;
import kr.co.unipoint.asset.inventory.application.CutoverView;
import kr.co.unipoint.asset.inventory.application.LedgerLineView;
import kr.co.unipoint.asset.inventory.application.PeriodClosingOverview;
import kr.co.unipoint.asset.inventory.application.PeriodClosingView;
import kr.co.unipoint.asset.inventory.application.StockBalanceView;
import kr.co.unipoint.asset.inventory.application.StockCountView;
import kr.co.unipoint.asset.inventory.application.StockTransactionLineView;
import kr.co.unipoint.asset.inventory.application.StockTransactionView;
import org.mapstruct.Mapper;

/** 재고 조회 결과 → 응답 (docs/dev/conventions.md 3절). 안의 참조(제품·위치 등)는 조회 결과의 record를 그대로 쓴다. */
@Mapper(config = CommonMapperConfig.class)
public interface InventoryResponseMapper {

    CutoverResponse toResponse(CutoverView cutover);

    StockBalanceResponse toResponse(StockBalanceView balance);

    StockTransactionResponse toResponse(StockTransactionView transaction);

    LedgerLineResponse toResponse(LedgerLineView line);

    StockTransactionLineResponse toResponse(StockTransactionLineView line);

    StockCountResponse toResponse(StockCountView count);

    PeriodClosingResponse toResponse(PeriodClosingView closing);

    PeriodClosingListResponse toResponse(PeriodClosingOverview overview);
}
