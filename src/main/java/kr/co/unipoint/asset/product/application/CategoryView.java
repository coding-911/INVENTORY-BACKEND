package kr.co.unipoint.asset.product.application;

import java.util.UUID;

/** 품목군 한 건 (응답 객체 {@code Category}, API 명세서 3절). */
public record CategoryView(UUID id, String code, String name, int sortOrder, boolean active) {}
