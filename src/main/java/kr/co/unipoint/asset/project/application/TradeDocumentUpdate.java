package kr.co.unipoint.asset.project.application;

import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.project.domain.TradeDocumentFields;
import kr.co.unipoint.asset.project.domain.TradeLineFields;

/**
 * 거래 문서 수정 내용 (API 목록 "거래 문서 수정").
 *
 * @param header 보낸 머리 항목. null인 항목은 그대로 둔다
 * @param lines 보내면 문서 품목 전체다(없는 줄은 빼고, id 없는 줄은 더한다). null이면 품목을 그대로 둔다
 */
public record TradeDocumentUpdate(int version, TradeDocumentFields header, List<LineUpdate> lines) {

    /**
     * @param id 기존 줄. 새 줄이면 null
     * @param openingFulfilledQuantity 기준일 이전 처리 수량. null이면 그대로(새 줄은 0)
     */
    public record LineUpdate(UUID id, TradeLineFields fields, Integer openingFulfilledQuantity) {}
}
