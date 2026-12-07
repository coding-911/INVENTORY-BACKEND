package kr.co.unipoint.asset.inventory.web.request;

import jakarta.validation.constraints.NotBlank;

/** 월 마감 해제 요청. @param reason 해제 사유(필수, #17) */
public record PeriodReopenRequest(@NotBlank String reason) {}
