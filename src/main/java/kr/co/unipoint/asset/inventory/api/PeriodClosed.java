package kr.co.unipoint.asset.inventory.api;

import java.time.YearMonth;

/**
 * 한 달을 마감했다 (docs/dev/directory-structure.md 5절 규칙 6). 마감 트랜잭션 안에서 스냅샷을 만든 뒤 동기로 알린다. 위 모듈이 받아 그달 말일 기준 값을
 * 저장하고(cost: 재고 평가액), 예외를 던지면 마감도 저장되지 않는다.
 *
 * @param snapshotVersion 이번 마감의 스냅샷 버전. 해제한 뒤 다시 마감하면 올라간다
 */
public record PeriodClosed(YearMonth period, int snapshotVersion) {}
