package kr.co.unipoint.asset.inventory.api;

import java.time.LocalDate;
import java.util.Optional;

/** 다른 모듈이 월 마감 여부와 기준일을 물을 때 쓴다 (docs/dev/directory-structure.md 5절). 구현은 inventory. */
public interface PeriodClosings {

    /** 마감된 달이 하나라도 있는지. 있으면 거래 문서의 기준일 이전 처리 수량을 바꿀 수 없다(INV-55). */
    boolean anyClosed();

    /**
     * 기준일을 공유 잠금(FOR SHARE)하고 준다. 잠근 동안 기준일 바꾸기가 기다리므로, 기준일 이전 납품 장비를 넣는 동안 기준일이 바뀌지 않는다(INV-58). 호출하는 쪽
     * 트랜잭션 안에서 부른다. 정하지 않았으면 빈 값.
     */
    Optional<LocalDate> lockCutoverDate();
}
