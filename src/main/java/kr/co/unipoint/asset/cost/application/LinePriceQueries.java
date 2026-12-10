package kr.co.unipoint.asset.cost.application;

import java.util.Optional;
import java.util.UUID;

/** 거래 품목 단가 조회. 구현은 {@code infrastructure/persistence}. */
public interface LinePriceQueries {

    /** 삭제되지 않은 문서의 품목 단가. 없거나 삭제된 문서면 빈 값. */
    Optional<TradeDocumentPricesView> findDocument(UUID documentId);
}
