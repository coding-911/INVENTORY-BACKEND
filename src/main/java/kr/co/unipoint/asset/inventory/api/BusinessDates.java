package kr.co.unipoint.asset.inventory.api;

import java.time.LocalDate;

/**
 * 원장을 쓰지 않는 처리(현장 직납과 그 취소)가 업무 날짜 규칙을 지킬 때 쓴다 (API 명세서 1.10, INV-15·16·46). 마감은 inventory가 맡으므로 inventory가
 * 구현한다. 호출하는 쪽 트랜잭션 안에서 부른다.
 */
public interface BusinessDates {

    /**
     * 미래 → {@code BUSINESS_DATE_FUTURE}, 7일보다 지남 → {@code BUSINESS_DATE_TOO_OLD}, 마감된 달 → {@code PERIOD_CLOSED}. 그 달을 공유
     * 잠금해 이 트랜잭션이 끝날 때까지 그 달이 마감되지 않게 한다.
     *
     * @param canCorrectRecords {@code RECORD_CORRECT}가 있으면 7일 제한을 보지 않는다
     */
    void checkPosting(LocalDate businessDate, boolean canCorrectRecords);
}
