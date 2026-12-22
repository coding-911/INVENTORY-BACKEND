package kr.co.unipoint.asset.project.web.response;

import java.util.List;
import kr.co.unipoint.asset.common.api.CommonMapperConfig;
import kr.co.unipoint.asset.project.application.ProjectView;
import kr.co.unipoint.asset.project.application.PurchaseSalesComparisonView;
import kr.co.unipoint.asset.project.application.Refs;
import kr.co.unipoint.asset.project.application.TradeDocumentService;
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

    @Mapping(target = "releasedAllocations", ignore = true)
    TradeDocumentResponse toResponse(TradeDocumentView document);

    /** 잔량 마감 응답: 문서 + 풀린 예정 배정. */
    default TradeDocumentResponse toResponse(TradeDocumentService.ClosedLine closed) {
        TradeDocumentResponse d = toResponse(closed.document());
        List<Refs.ReleasedAllocationRef> released = closed.released().stream()
                .map(r -> new Refs.ReleasedAllocationRef(
                        r.id(),
                        r.projectId() == null
                                ? null
                                : new Refs.ProjectRef(r.projectId(), r.projectCode(), r.projectName()),
                        r.loanDocumentId() == null ? null : new Refs.LoanDocumentRef(r.loanDocumentId(), r.loanNo()),
                        new Refs.ProductRef(r.productId(), r.itemCode(), r.productName(), r.unit()),
                        r.quantity()))
                .toList();
        return new TradeDocumentResponse(
                d.id(),
                d.project(),
                d.tradeType(),
                d.partner(),
                d.documentNo(),
                d.documentDate(),
                d.status(),
                d.note(),
                d.copiedFromDocument(),
                d.lines(),
                d.createdAt(),
                d.updatedAt(),
                d.deletedAt(),
                d.deletedBy(),
                d.version(),
                d.progress(),
                released);
    }

    TradeLineResponse toResponse(TradeLineView line);

    PurchaseSalesComparisonResponse toResponse(PurchaseSalesComparisonView comparison);

    PurchaseSalesComparisonResponse.ComparisonItemResponse toResponse(PurchaseSalesComparisonView.ComparisonItem item);

    PurchaseSalesComparisonResponse.ComparisonLineResponse toResponse(PurchaseSalesComparisonView.ComparisonLine line);
}
