package kr.co.unipoint.asset.inventory.application;

import java.time.OffsetDateTime;
import java.util.List;
import kr.co.unipoint.asset.inventory.application.Refs.UserRef;

/**
 * 한 달의 마감 상태 (응답 객체 {@code PeriodClosing}).
 *
 * @param period {@code YYYY-MM}
 * @param status {@code OPEN}·{@code CLOSED}
 * @param closedAt 마감되지 않았으면 null
 * @param snapshotVersion 마지막으로 만든 스냅샷 버전. 마감한 적이 없으면 0
 * @param closable 마감할 차례인지(끝난 달이고 앞 달이 마감됨). 막는 것(실사·점검 결과)은 따로 본다
 * @param reopenable 해제할 차례인지(마감됐고 뒤 달이 마감되지 않음)
 * @param unfinishedCountNos 기준일이 이 달인데 끝나지 않은 실사. 있으면 마감할 수 없다
 * @param events 마감·해제 이력. 오래된 것부터
 */
public record PeriodClosingView(
        String period,
        String status,
        OffsetDateTime closedAt,
        UserRef closedBy,
        int snapshotVersion,
        boolean closable,
        boolean reopenable,
        List<String> unfinishedCountNos,
        List<ClosingEvent> events) {

    public PeriodClosingView {
        unfinishedCountNos = List.copyOf(unfinishedCountNos);
        events = List.copyOf(events);
    }

    /**
     * @param action {@code CLOSE}·{@code REOPEN}
     * @param reason 해제 사유. 마감이면 null
     */
    public record ClosingEvent(String action, String reason, UserRef actedBy, OffsetDateTime actedAt) {}
}
