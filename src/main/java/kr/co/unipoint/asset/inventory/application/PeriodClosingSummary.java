package kr.co.unipoint.asset.inventory.application;

import java.time.OffsetDateTime;
import kr.co.unipoint.asset.inventory.application.Refs.UserRef;

/**
 * 월 마감 목록의 달 하나. 이력·실사 번호는 달 상세({@link PeriodClosingView})에서 본다.
 *
 * @param unfinishedStockCounts 기준일이 이 달인데 끝나지 않은 실사 수
 */
public record PeriodClosingSummary(
        String period,
        String status,
        OffsetDateTime closedAt,
        UserRef closedBy,
        int snapshotVersion,
        boolean closable,
        boolean reopenable,
        int unfinishedStockCounts) {}
