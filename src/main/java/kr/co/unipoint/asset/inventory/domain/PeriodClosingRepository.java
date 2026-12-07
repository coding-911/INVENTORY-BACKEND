package kr.co.unipoint.asset.inventory.domain;

import java.util.Optional;

/** 월 마감 저장소. 구현은 {@code infrastructure/persistence}. */
public interface PeriodClosingRepository {

    /** 그 달({@code YYYY-MM})의 마감 행을 잠그고(FOR UPDATE) 준다. 한 번도 마감하지 않은 달이면 빈 값. */
    Optional<PeriodClosing> findForUpdate(String period);

    PeriodClosing saveAndFlush(PeriodClosing closing);
}
