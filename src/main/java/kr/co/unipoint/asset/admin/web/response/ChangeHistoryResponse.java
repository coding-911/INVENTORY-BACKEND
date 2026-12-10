package kr.co.unipoint.asset.admin.web.response;

import java.time.OffsetDateTime;
import java.util.UUID;
import kr.co.unipoint.asset.admin.application.AdminRefs.UserRef;
import kr.co.unipoint.asset.admin.application.ChangeTargetType;

/**
 * 응답 객체 {@code ChangeHistory} (API 명세서 3절). 제품·거래처·프로젝트를 가리키는 값은 이름으로 온다.
 *
 * @param targetId 거래 문서·대차·제품·배정은 그 id, 장비·보증은 장비 id, 마감은 null
 * @param targetLabel 사람이 읽는 대상 (예: "PO-2026-0001", "01230850 UPS 3kVA · 시리얼 SN-1", "2026-11")
 * @param lineNo 문서 품목의 변경이면 품목 번호
 * @param field 바뀐 항목. 거래 문서·대차·제품은 필드 이름(예: {@code quantity}, {@code settlementMethod}, {@code deleted}), 장비는
 *     {@code SERIAL_CORRECTED}·{@code SERIAL_CONFIRMED}·{@code NOTE_CHANGED}·{@code FIELD_REPAIR}, 보증은 {@code period}, 배정은
 *     {@code ALLOCATE}·{@code CHANGE}·{@code RELEASE}·{@code MOVE_OUT}·{@code MOVE_IN}, 마감은 {@code CLOSE}·{@code REOPEN}
 * @param newValue 배정은 수량(변경은 늘거나 준 수량), 현장 수리는 고친 내용, 보증은 "시작일 ~ 만료일"
 */
public record ChangeHistoryResponse(
        UUID id,
        ChangeTargetType targetType,
        UUID targetId,
        String targetLabel,
        Integer lineNo,
        String field,
        String oldValue,
        String newValue,
        String reason,
        UserRef changedBy,
        OffsetDateTime changedAt) {}
