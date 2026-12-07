package kr.co.unipoint.asset.inventory.web.response;

import java.time.OffsetDateTime;
import java.util.List;
import kr.co.unipoint.asset.inventory.application.PeriodClosingView.ClosingEvent;
import kr.co.unipoint.asset.inventory.application.Refs.UserRef;

/**
 * 응답 객체 {@code PeriodClosing} (API 명세서 3절).
 *
 * @param period {@code YYYY-MM}
 * @param status {@code OPEN}·{@code CLOSED}
 * @param closedAt 마감되지 않았으면 null
 * @param closedBy 마감되지 않았으면 null
 * @param snapshotVersion 마지막으로 만든 월말 재고 스냅샷 버전. 마감한 적이 없으면 0
 * @param closable 마감할 차례인지(끝난 달이고 앞 달이 마감됨). 끝나지 않은 실사·정합성 점검 결과가 있으면 그래도 막힌다
 * @param reopenable 해제할 차례인지(마감됐고 뒤 달이 마감되지 않음)
 * @param unfinishedCountNos 기준일이 이 달인데 끝나지 않은 실사 번호
 * @param events 마감·해제 이력. 오래된 것부터
 */
public record PeriodClosingResponse(
        String period,
        String status,
        OffsetDateTime closedAt,
        UserRef closedBy,
        int snapshotVersion,
        boolean closable,
        boolean reopenable,
        List<String> unfinishedCountNos,
        List<ClosingEvent> events) {}
