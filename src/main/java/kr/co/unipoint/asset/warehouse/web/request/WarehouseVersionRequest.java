package kr.co.unipoint.asset.warehouse.web.request;

import jakarta.validation.constraints.NotNull;

/** 창고·위치 삭제 요청 (API 명세서 1.6). 조회 응답의 version을 보낸다. */
public record WarehouseVersionRequest(@NotNull Integer version) {}
