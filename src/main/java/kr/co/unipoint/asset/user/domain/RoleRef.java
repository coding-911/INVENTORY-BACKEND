package kr.co.unipoint.asset.user.domain;

import java.util.UUID;

/** 계정의 역할 (응답 {@code Me}·{@code User}의 role, API 명세서 3절). */
public record RoleRef(UUID id, String code, String name) {}
