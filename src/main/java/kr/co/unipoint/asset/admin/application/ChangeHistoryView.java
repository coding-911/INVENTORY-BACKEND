package kr.co.unipoint.asset.admin.application;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 통합 변경 이력 한 줄 (응답 객체 {@code ChangeHistory}). 다른 기록을 가리키는 값(제품·거래처·프로젝트 id)은 사람이 읽는 이름으로 바꿔 보낸다.
 *
 * @param targetId 대상 종류마다 뜻이 다르다({@link ChangeTargetType}). 마감이면 null
 * @param targetLabel 사람이 읽는 대상 (예: "PO-2026-0001", "01230850 UPS 3kVA · 시리얼 SN-1", "2026-11")
 * @param lineNo 문서 품목의 변경이면 품목 번호
 * @param field 바뀐 항목. 배정·마감은 동작({@code ALLOCATE}·{@code CLOSE} 등), 장비는 이력 유형({@code SERIAL_CORRECTED} 등), 보증은 {@code period}
 * @param newValue 배정은 수량, 현장 수리는 고친 내용, 보증은 "시작일 ~ 만료일"
 */
public record ChangeHistoryView(
        UUID id,
        String targetType,
        UUID targetId,
        String targetLabel,
        Integer lineNo,
        String field,
        String oldValue,
        String newValue,
        String reason,
        AdminRefs.UserRef changedBy,
        OffsetDateTime changedAt) {}
