package kr.co.unipoint.asset.inventory.domain;

import java.util.UUID;

/**
 * 승인 대기 묶음의 요청 줄 ({@code inventory.draft_lines}). 승인하면 이 줄대로 원장 줄을 쓴다.
 *
 * @param delta 승인하면 쓸 수량 증감. 시리얼 장비는 장비마다 ±1
 * @param equipmentId 시리얼 장비면 그 장비, 아니면 null
 */
public record DraftLine(int lineNo, StockKey key, int delta, UUID equipmentId) {}
