package kr.co.unipoint.asset.project.api;

import java.util.List;
import java.util.UUID;

/**
 * 단가가 빠진 거래 문서 (RL9). 거래 문서 목록의 "단가 빠진 문서만" 조건이 묻는다. 금액은 cost만 알므로 cost가 구현한다(모듈 의존 규칙 7). 구현이 없으면 빠진
 * 문서가 없는 것으로 본다.
 */
public interface TradeDocumentPriceGaps {

    /** 삭제·취소되지 않은 문서 중 단가가 없는 품목(삭제되지 않은)이 하나라도 있는 문서. */
    List<UUID> documentsMissingPrice();
}
