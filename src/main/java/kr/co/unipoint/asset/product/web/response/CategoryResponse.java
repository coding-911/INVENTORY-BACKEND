package kr.co.unipoint.asset.product.web.response;

import java.util.UUID;

/**
 * 응답 객체 {@code Category} (API 명세서 3절).
 *
 * @param hasProducts 이 품목군을 가리키는 제품이 있음(삭제한 제품 포함). true면 지울 수 없다
 */
public record CategoryResponse(
        UUID id, String code, String name, int sortOrder, boolean isActive, boolean hasProducts) {}
