package kr.co.unipoint.asset.admin.application;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * 정합성 점검 결과 (응답 객체 {@code IntegrityResult}).
 *
 * @param checkName 점검 항목 이름
 * @param targetLabel 사람이 읽는 대상 (예: "01230850 UPS 3kVA · A-01 1층 선반 · 정상 · 자사")
 * @param target 화면에서 열 대상(처리·장비·제품·거래 문서). 열 화면이 없는 대상이면 null
 * @param summary detail에서 화면에 보일 값 (예: "현재 재고 17 · 원장 합계 12")
 * @param detail 점검마다 모양이 다른 어긋난 내용
 * @param resolvedAt 해결되지 않았으면 null
 */
public record IntegrityResultView(
        UUID id,
        String checkCode,
        String checkName,
        String targetType,
        String targetKey,
        String targetLabel,
        AdminRefs.TargetRef target,
        String summary,
        Map<String, Object> detail,
        OffsetDateTime firstFoundAt,
        OffsetDateTime lastFoundAt,
        OffsetDateTime resolvedAt) {}
