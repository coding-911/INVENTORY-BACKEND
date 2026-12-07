package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import kr.co.unipoint.asset.inventory.application.PeriodClosingView.ClosingEvent;
import kr.co.unipoint.asset.inventory.application.Refs.UserRef;

/** 월 마감 조회. 구현은 {@code infrastructure/persistence}. */
public interface PeriodClosingQueries {

    /** 기준일. 정하지 않았으면 빈 값. */
    Optional<LocalDate> cutoverDate();

    /** 마감한 적이 있는 달. 달 순서. */
    List<Row> rows();

    /** 마감·해제 이력. 달·시각 순서. */
    List<PeriodEvent> events();

    /** 끝나지 않은(준비·진행 중·승인 대기) 실사. 실사 번호 순서. */
    List<UnfinishedCount> unfinishedCounts();

    /** @param period {@code YYYY-MM} */
    record Row(String period, String status, OffsetDateTime closedAt, UserRef closedBy, int snapshotVersion) {}

    record PeriodEvent(String period, ClosingEvent event) {}

    record UnfinishedCount(String countNo, LocalDate baseDate) {}
}
