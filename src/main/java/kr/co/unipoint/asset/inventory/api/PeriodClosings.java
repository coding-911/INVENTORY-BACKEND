package kr.co.unipoint.asset.inventory.api;

/** 다른 모듈이 월 마감 여부를 물을 때 쓴다 (docs/dev/directory-structure.md 5절). 구현은 inventory. */
public interface PeriodClosings {

    /** 마감된 달이 하나라도 있는지. 있으면 거래 문서의 기준일 이전 처리 수량을 바꿀 수 없다(INV-55). */
    boolean anyClosed();
}
