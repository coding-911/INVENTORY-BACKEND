package kr.co.unipoint.asset.user.application;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * 역할 한 건 (응답 객체 {@code Role}, API 명세서 3절).
 *
 * @param permissions 역할에 넣은 권한 코드, 권한 목록 순서
 * @param updatedAt 고친 적이 없으면 null
 */
public record RoleView(
        UUID id,
        String code,
        String name,
        String description,
        List<String> permissions,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        int version) {}
