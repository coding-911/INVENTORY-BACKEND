package kr.co.unipoint.asset.loan.web.response;

import kr.co.unipoint.asset.common.api.CommonMapperConfig;
import kr.co.unipoint.asset.loan.application.LoanChangeView;
import kr.co.unipoint.asset.loan.application.LoanDocumentView;
import kr.co.unipoint.asset.loan.application.LoanLineView;
import kr.co.unipoint.asset.loan.application.LoanService.LoanResult;
import kr.co.unipoint.asset.loan.application.LoanSettlementView;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/** 대차 View → 응답. */
@Mapper(config = CommonMapperConfig.class)
public interface LoanResponseMapper {

    @Mapping(target = "reviewRequestId", ignore = true)
    LoanDocumentResponse toResponse(LoanDocumentView document);

    @Mapping(target = ".", source = "document")
    @Mapping(target = "reviewRequestId", source = "reviewRequestId")
    LoanDocumentResponse toResponse(LoanResult result);

    LoanDocumentResponse.Approval toResponse(LoanDocumentView.Approval approval);

    LoanLineResponse toResponse(LoanLineView line);

    LoanChangeResponse toResponse(LoanChangeView change);

    LoanSettlementResponse toResponse(LoanSettlementView settlement);
}
