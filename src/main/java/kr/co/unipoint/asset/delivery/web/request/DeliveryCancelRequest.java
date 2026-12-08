package kr.co.unipoint.asset.delivery.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** 직납 회차 취소 요청 (API 목록 "직납 회차 취소"). */
public record DeliveryCancelRequest(
        @NotBlank String reason, @NotNull Integer version) {}
