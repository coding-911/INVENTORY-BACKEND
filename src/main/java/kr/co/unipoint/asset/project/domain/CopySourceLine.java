package kr.co.unipoint.asset.project.domain;

import java.util.UUID;

/** 매입·매출 비교에서 반대쪽 문서로 복사할 품목(빼지 않은 줄, 삭제되지 않은 문서). {@code quantity}는 잔량 마감한 수량을 뺀 값이다. */
public record CopySourceLine(
        UUID id,
        UUID documentId,
        UUID projectId,
        TradeType tradeType,
        TradeDocumentStatus status,
        UUID productId,
        int quantity,
        TradeRoute route) {}
