package kr.co.unipoint.asset.cost.web.response;

import java.math.BigDecimal;
import java.util.List;
import kr.co.unipoint.asset.common.api.CommonMapperConfig;
import kr.co.unipoint.asset.cost.application.CostChangeView;
import kr.co.unipoint.asset.cost.application.ExtraCostView;
import kr.co.unipoint.asset.cost.application.LoanFeeView;
import kr.co.unipoint.asset.cost.application.OpeningCostView;
import kr.co.unipoint.asset.cost.application.ProjectMarginView;
import kr.co.unipoint.asset.cost.application.StockValuationView;
import kr.co.unipoint.asset.cost.application.TradeDocumentPricesView;
import org.mapstruct.Mapper;

/** 단가 조회 결과 → 응답 (docs/dev/conventions.md 3절). 금액은 DB 값 그대로의 문자열(API 명세서 1.8). */
@Mapper(config = CommonMapperConfig.class)
public interface CostResponseMapper {

    TradeDocumentPricesResponse toResponse(TradeDocumentPricesView prices);

    OpeningCostResponse toResponse(OpeningCostView cost);

    List<OpeningCostResponse> toOpeningResponses(List<OpeningCostView> costs);

    ExtraCostResponse toResponse(ExtraCostView cost);

    LoanFeeResponse toResponse(LoanFeeView fee);

    CostChangeResponse toResponse(CostChangeView change);

    StockValuationResponse.ValuationItem toResponse(StockValuationView.Item item);

    ProjectMarginResponse toResponse(ProjectMarginView margin);

    default String amount(BigDecimal value) {
        return value == null ? null : value.toPlainString();
    }
}
