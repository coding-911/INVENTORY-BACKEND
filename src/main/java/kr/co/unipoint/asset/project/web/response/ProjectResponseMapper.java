package kr.co.unipoint.asset.project.web.response;

import kr.co.unipoint.asset.common.api.CommonMapperConfig;
import kr.co.unipoint.asset.project.application.ProjectView;
import kr.co.unipoint.asset.project.application.PurchaseSalesComparisonView;
import kr.co.unipoint.asset.project.application.TradeDocumentView;
import kr.co.unipoint.asset.project.application.TradeLineView;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/** 프로젝트·거래 문서·매입·매출 비교 조회 결과 → 응답 (docs/dev/conventions.md 3절). */
@Mapper(config = CommonMapperConfig.class)
public interface ProjectResponseMapper {

    @Mapping(target = "isStock", source = "stock")
    ProjectResponse toResponse(ProjectView project);

    ProjectDocumentResponse toResponse(ProjectView.DocumentSummary document);

    TradeDocumentResponse toResponse(TradeDocumentView document);

    TradeLineResponse toResponse(TradeLineView line);

    PurchaseSalesComparisonResponse toResponse(PurchaseSalesComparisonView comparison);

    PurchaseSalesComparisonResponse.ComparisonItemResponse toResponse(PurchaseSalesComparisonView.ComparisonItem item);

    PurchaseSalesComparisonResponse.ComparisonLineResponse toResponse(PurchaseSalesComparisonView.ComparisonLine line);
}
