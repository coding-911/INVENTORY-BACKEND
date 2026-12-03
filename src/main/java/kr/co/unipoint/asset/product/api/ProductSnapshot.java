package kr.co.unipoint.asset.product.api;

import java.util.UUID;

/**
 * 재고 처리가 보는 제품 값. 원장 줄의 Item Code·제품명 사본과 시리얼 처리 여부, 사용 중지 검사(INV-70)에 쓴다.
 *
 * @param active 사용 중인지
 */
public record ProductSnapshot(UUID id, String itemCode, String productName, boolean serialManaged, boolean active) {}
