package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.util.List;

/**
 * 월 마감 목록.
 *
 * @param cutoverDate 기준일. 정하지 않았으면 null이고 달 목록이 비어 있다
 * @param openIntegrityCount 해결되지 않은 정합성 점검 결과 수. 있으면 어느 달도 마감할 수 없다(INV-78)
 * @param periods 기준일이 속한 달부터 이번 달까지, 최근 달부터
 */
public record PeriodClosingOverview(LocalDate cutoverDate, long openIntegrityCount, List<PeriodClosingView> periods) {

    public PeriodClosingOverview {
        periods = List.copyOf(periods);
    }
}
