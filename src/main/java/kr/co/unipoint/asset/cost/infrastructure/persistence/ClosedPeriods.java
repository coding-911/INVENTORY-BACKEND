package kr.co.unipoint.asset.cost.infrastructure.persistence;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashSet;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;

/** 조회 화면에 보일 귀속월 마감 여부. 잠그지 않는다(쓰기 검사는 {@code PeriodClosings#lockClosed}). */
final class ClosedPeriods {

    private final Set<String> closed;

    private ClosedPeriods(Set<String> closed) {
        this.closed = closed;
    }

    static ClosedPeriods read(JdbcClient jdbc) {
        return new ClosedPeriods(
                new HashSet<>(jdbc.sql("SELECT period FROM inventory.period_closings WHERE status = 'CLOSED'")
                        .query(String.class)
                        .list()));
    }

    static String period(LocalDate date) {
        return date == null ? null : YearMonth.from(date).toString();
    }

    boolean contains(String period) {
        return period != null && closed.contains(period);
    }
}
