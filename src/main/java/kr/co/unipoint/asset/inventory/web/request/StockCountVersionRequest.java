package kr.co.unipoint.asset.inventory.web.request;

import jakarta.validation.constraints.NotNull;

/** 실사 시작 요청. 받은 version을 보낸다. */
public record StockCountVersionRequest(@NotNull Integer version) {}
