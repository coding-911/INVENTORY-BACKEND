package kr.co.unipoint.asset.inventory.domain;

/** 마감·해제 이력 저장소. 넣기만 한다. 구현은 {@code infrastructure/persistence}. */
public interface PeriodClosingEventRepository {

    PeriodClosingEvent saveAndFlush(PeriodClosingEvent event);
}
