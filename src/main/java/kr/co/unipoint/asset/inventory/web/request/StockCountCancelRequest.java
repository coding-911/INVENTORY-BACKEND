package kr.co.unipoint.asset.inventory.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** 실사 취소 요청. 사유는 실사 비고에 남는다. */
public record StockCountCancelRequest(
        @NotNull Integer version, @NotBlank String reason) {}
