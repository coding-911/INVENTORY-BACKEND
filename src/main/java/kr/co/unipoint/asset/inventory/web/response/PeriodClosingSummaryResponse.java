package kr.co.unipoint.asset.inventory.web.response;

import java.time.OffsetDateTime;
import kr.co.unipoint.asset.inventory.application.Refs.UserRef;

/**
 * 월 마감 목록의 달 하나. 이력과 끝나지 않은 실사 번호는 달 상세({@code PeriodClosing})에 있다.
 *
 * @param period {@code YYYY-MM}
 * @param status {@code OPEN}·{@code CLOSED}
 * @param closable 마감할 차례인지(끝난 달이고 앞 달이 마감됨)
 * @param reopenable 해제할 차례인지(마감됐고 뒤 달이 마감되지 않음)
 * @param unfinishedStockCounts 기준일이 이 달인데 끝나지 않은 실사 수
 */
public record PeriodClosingSummaryResponse(
        String period,
        String status,
        OffsetDateTime closedAt,
        UserRef closedBy,
        int snapshotVersion,
        boolean closable,
        boolean reopenable,
        int unfinishedStockCounts) {}
