package kr.co.unipoint.asset.product.web.response;

import java.util.UUID;

/** 응답 객체 {@code Category} (API 명세서 3절). */
public record CategoryResponse(UUID id, String code, String name, int sortOrder, boolean isActive) {}
