package kr.co.unipoint.asset.admin.web.request;

import jakarta.validation.constraints.NotNull;

/** 승인 요청 (API 목록 "승인"). @param reason 승인 의견. 비어도 된다 */
public record ReviewApproveRequest(@NotNull Integer version, String reason) {}
