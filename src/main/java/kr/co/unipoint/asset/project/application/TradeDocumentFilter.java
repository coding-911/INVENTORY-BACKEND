package kr.co.unipoint.asset.project.application;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.project.domain.TradeDocumentStatus;
import kr.co.unipoint.asset.project.domain.TradeRoute;
import kr.co.unipoint.asset.project.domain.TradeType;

/**
 * 거래 문서 목록 검색 조건 (API 목록 "거래 문서 목록"). 모두 주지 않으면 조건 없음.
 *
 * @param tradeTypes 구분 중 하나(예: 발주서·선발주 = 입고할 문서). 비었으면 보지 않는다
 * @param statuses 상태 중 하나. 비었으면 보지 않는다
 * @param documentNo 문서번호에 들어 있는 글자(대소문자 무시). 비었으면 null
 * @param documentDateFrom 문서일 시작(포함)
 * @param documentDateTo 문서일 끝(포함)
 * @param productId 이 제품의 품목이 있는 문서
 * @param route 이 경로의 품목이 있는 문서
 * @param hasRemaining true면 잔량이 남은 품목이 있는 문서, false면 없는 문서. productId·route를 함께 주면 그 품목만 본다
 * @param fulfilled true면 입고·납품한 품목이 있는 문서, false면 없는 문서(기준일 이전 처리는 보지 않는다, 대차 거래 전환에 쓸 문서)
 * @param deleted true면 삭제된 문서만, 아니면 삭제되지 않은 문서만(PRJ-05)
 * @param priceMissingIds 단가 빠진 문서만 볼 때 그 문서들({@link kr.co.unipoint.asset.project.api.TradeDocumentPriceGaps}). 보지
 *     않으면 null
 */
public record TradeDocumentFilter(
        UUID projectId,
        List<TradeType> tradeTypes,
        UUID partnerId,
        List<TradeDocumentStatus> statuses,
        String documentNo,
        LocalDate documentDateFrom,
        LocalDate documentDateTo,
        UUID productId,
        TradeRoute route,
        Boolean hasRemaining,
        Boolean fulfilled,
        boolean deleted,
        List<UUID> priceMissingIds) {

    public TradeDocumentFilter {
        tradeTypes = tradeTypes == null ? List.of() : List.copyOf(tradeTypes);
        statuses = statuses == null ? List.of() : List.copyOf(statuses);
        documentNo = documentNo == null || documentNo.isBlank() ? null : documentNo.strip();
    }

    public TradeDocumentFilter withPriceMissing(List<UUID> ids) {
        return new TradeDocumentFilter(
                projectId,
                tradeTypes,
                partnerId,
                statuses,
                documentNo,
                documentDateFrom,
                documentDateTo,
                productId,
                route,
                hasRemaining,
                fulfilled,
                deleted,
                List.copyOf(ids));
    }
}
