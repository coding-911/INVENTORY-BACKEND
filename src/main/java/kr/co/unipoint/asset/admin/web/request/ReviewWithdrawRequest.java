package kr.co.unipoint.asset.admin.web.request;

import jakarta.validation.constraints.NotNull;

/** 승인 요청 거두기 (API 목록 "승인 요청 거두기"). @param reason 거둔 사유. 비어도 된다 */
public record ReviewWithdrawRequest(@NotNull Integer version, String reason) {}
