package kr.co.unipoint.asset.cost.web;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.CsvExport;
import kr.co.unipoint.asset.cost.application.StockValuationFilter;
import kr.co.unipoint.asset.cost.application.StockValuationService;
import kr.co.unipoint.asset.cost.application.StockValuationView;
import kr.co.unipoint.asset.cost.web.response.CostResponseMapper;
import kr.co.unipoint.asset.cost.web.response.StockValuationResponse;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 창고 재고 평가액 (API 목록 "창고 재고 평가액", 재고 원장 처리 규칙 14절, #80). {@code COST_VIEW}. */
@RestController
@RequestMapping("/api/v1/cost/stock-valuation")
class StockValuationController {

    private final StockValuationService service;
    private final CostResponseMapper mapper;

    StockValuationController(StockValuationService service, CostResponseMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    /**
     * 자사 소유 재고(대여처·수리처 포함, 빌려 온 재고 제외) × 제품별 이동평균 단가. 단가를 모르는 재고는 평가액에 넣지 않고 수량을 따로 준다. 제품은 Item Code
     * 순. 기준일이 미래면 400. 기준일이 마감된 달의 말일이면 마감 때 저장한 값을 준다({@code closedPeriod}).
     *
     * @param asOfDate 이 날짜까지의 처리로 계산한다. 비우면 오늘
     * @param warehouseId 이 창고의 자사 창고 위치에 있는 재고만(대여처·수리처는 빠진다). 이동평균은 회사 전체 기준이다
     * @param keyword Item Code·제품명에 들어간 글자
     * @param unknownOnly true면 단가 모르는 수량이 있는 제품만(합계도 그 제품만)
     * @param pageable 정렬: {@code itemCode}(기본)·{@code productName}·{@code quantity}·{@code movingAverageKrw}·{@code
     *     amountKrw}·{@code unknownQuantity}
     */
    @GetMapping
    @PreAuthorize("hasAuthority('COST_VIEW')")
    ApiResponse<StockValuationResponse> get(
            @RequestParam(required = false) LocalDate asOfDate,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) UUID productId,
            @RequestParam(required = false) UUID warehouseId,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "false") boolean unknownOnly,
            @ParameterObject Pageable pageable) {
        StockValuationView view = service.valuation(
                new StockValuationFilter(asOfDate, categoryId, productId, warehouseId, keyword, unknownOnly), pageable);
        return ApiResponse.ok(new StockValuationResponse(
                view.asOfDate(),
                view.closedPeriod(),
                mapper.amount(view.totalKrw()),
                view.unknownQuantity(),
                view.items().getContent().stream().map(mapper::toResponse).toList(),
                view.items().getNumber() + 1,
                view.items().getSize(),
                view.items().getTotalElements()));
    }

    /**
     * 창고 재고 평가액 내보내기(CSV, TB11). 조건·정렬은 평가액 조회와 같고 열은 화면과 같다(Item Code·제품명·품목군·수량·단위·이동평균 단가·평가액·단가 모름).
     * 금액은 원화이고 천 단위 쉼표 없이 소수 그대로다. 파일 이름의 날짜는 기준일이다. 평가는 한 번에 계산하므로 쪽으로 나누지 않고 한 번에 읽는다. 50,000줄이 넘으면
     * 400 {@code EXPORT_TOO_LARGE}.
     */
    @GetMapping("/export")
    @PreAuthorize("hasAuthority('COST_VIEW')")
    ResponseEntity<byte[]> export(
            @RequestParam(required = false) LocalDate asOfDate,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) UUID productId,
            @RequestParam(required = false) UUID warehouseId,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "false") boolean unknownOnly,
            @ParameterObject Sort sort) {
        StockValuationView view = service.valuation(
                new StockValuationFilter(asOfDate, categoryId, productId, warehouseId, keyword, unknownOnly),
                PageRequest.of(0, CsvExport.MAX_ROWS, sort));
        CsvExport.checkSize(view.items().getTotalElements());
        List<List<Object>> rows = view.items().getContent().stream()
                .map(item -> Arrays.<Object>asList(
                        item.product().itemCode(),
                        item.product().productName(),
                        item.product().categoryName(),
                        item.quantity(),
                        item.product().unit(),
                        item.movingAverageKrw(),
                        item.amountKrw(),
                        item.unknownQuantity()))
                .toList();
        return CsvExport.response("재고_평가액", view.asOfDate(), HEADER, rows);
    }

    private static final List<String> HEADER =
            List.of("Item Code", "제품명", "품목군", "수량", "단위", "이동평균 단가(원)", "평가액(원)", "단가 모름");
}
