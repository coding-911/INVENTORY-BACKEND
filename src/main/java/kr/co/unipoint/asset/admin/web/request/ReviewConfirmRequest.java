package kr.co.unipoint.asset.admin.web.request;

import jakarta.validation.constraints.NotNull;

/** 확인 요청 (API 목록 "확인 (사후 확인)"). @param note 확인 메모. 비어도 된다 */
public record ReviewConfirmRequest(@NotNull Integer version, String note) {}
