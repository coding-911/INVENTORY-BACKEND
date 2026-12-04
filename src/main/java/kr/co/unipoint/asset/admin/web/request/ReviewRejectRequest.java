package kr.co.unipoint.asset.admin.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** 반려 요청 (API 목록 "반려"). 사유는 필수다. */
public record ReviewRejectRequest(
        @NotNull Integer version, @NotBlank String reason) {}
