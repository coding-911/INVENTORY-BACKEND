package kr.co.unipoint.asset.user.web.request;

import jakarta.validation.constraints.NotNull;

/**
 * 역할 삭제 요청 (API 목록 "역할 삭제").
 *
 * @param version 조회 응답의 값. 그사이 다른 사람이 바꿨으면 409 (API 명세서 1.6)
 */
public record RoleDeleteRequest(@NotNull Integer version) {}
