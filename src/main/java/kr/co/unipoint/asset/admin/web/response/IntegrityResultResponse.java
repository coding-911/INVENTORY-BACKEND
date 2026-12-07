package kr.co.unipoint.asset.admin.web.response;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.admin.application.AdminRefs.TargetRef;

/**
 * 응답 객체 {@code IntegrityResult} (API 명세서 3절).
 *
 * @param checkCode {@code C1}~{@code C16}
 * @param checkName 점검 항목 이름
 * @param targetType 어긋난 대상 유형. 예: {@code STOCK_KEY}, {@code EQUIPMENT}, {@code TRADE_LINE}
 * @param targetKey 대상 키. 재고 키처럼 여러 값이면 {@code |}로 잇는다
 * @param targetLabel 사람이 읽는 대상 (예: "01230850 UPS 3kVA · A-01 1층 선반 · 정상 · 자사")
 * @param target 화면에서 열 대상: {@code STOCK_TRANSACTION}·{@code EQUIPMENT}·{@code PRODUCT}·{@code TRADE_DOCUMENT}. 없으면 null
 * @param summary detail에서 화면에 보일 값 (예: "현재 재고 17 · 원장 합계 12")
 * @param detail 점검마다 모양이 다른 어긋난 내용
 * @param resolvedAt 해결되지 않았으면 null
 */
public record IntegrityResultResponse(
        UUID id,
        String checkCode,
        String checkName,
        String targetType,
        String targetKey,
        String targetLabel,
        TargetRef target,
        String summary,
        Map<String, Object> detail,
        OffsetDateTime firstFoundAt,
        OffsetDateTime lastFoundAt,
        OffsetDateTime resolvedAt) {}
