package kr.co.unipoint.asset.admin.application;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * 정합성 점검 결과 (응답 객체 {@code IntegrityResult}).
 *
 * @param checkName 점검 항목 이름
 * @param detail 점검마다 모양이 다른 어긋난 내용
 * @param resolvedAt 해결되지 않았으면 null
 */
public record IntegrityResultView(
        UUID id,
        String checkCode,
        String checkName,
        String targetType,
        String targetKey,
        Map<String, Object> detail,
        OffsetDateTime firstFoundAt,
        OffsetDateTime lastFoundAt,
        OffsetDateTime resolvedAt) {}
