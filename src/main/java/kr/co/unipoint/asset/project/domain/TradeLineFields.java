package kr.co.unipoint.asset.project.domain;

import java.util.UUID;

/**
 * 거래 품목의 제품·수량·경로·메모.
 *
 * @param route null이면 창고 경유
 */
public record TradeLineFields(UUID productId, int quantity, TradeRoute route, String note) {}
