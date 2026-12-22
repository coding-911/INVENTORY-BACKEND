package kr.co.unipoint.asset.product.application;

import java.util.UUID;

/**
 * 품목군 한 건 (응답 객체 {@code Category}, API 명세서 3절).
 *
 * @param hasProducts 이 품목군을 가리키는 제품이 있음(삭제한 제품 포함). true면 지울 수 없다
 */
public record CategoryView(UUID id, String code, String name, int sortOrder, boolean active, boolean hasProducts) {}
