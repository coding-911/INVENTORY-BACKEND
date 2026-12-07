package kr.co.unipoint.asset.inventory.domain;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/**
 * 월 마감이 쓰는 기록과 잠금 (재고 원장 처리 규칙 9.3, INV-46·47). 구현은 {@code infrastructure/persistence}.
 *
 * <p>마감과 처리가 겹치지 않게 달마다 잠근다. 처리는 그 달을 공유로, 마감은 단독으로 잠근다. 그래서 마감은 그 달 날짜로 진행 중인 처리가 끝난 뒤 스냅샷을 만들고, 마감하는
 * 동안 그 달 날짜의 새 처리는 기다렸다가 마감된 달로 막힌다. 행이 없는 달(처음 마감)도 잠글 수 있게 DB 권고 잠금(advisory lock)을 쓴다. 모두 호출하는 쪽
 * 트랜잭션이 끝날 때 풀린다.
 */
public interface ClosingRecords {

    /** 처리가 이 달 날짜로 원장을 쓰기 전에 부른다. 이 달을 공유 잠금하고 마감됐는지 준다(INV-46). */
    boolean lockForPosting(YearMonth period);

    /** 이 달이 마감됐는지. 잠그지 않는다(마감·해제 순서 잠금 안에서 앞 달을 볼 때). */
    boolean isClosed(YearMonth period);

    /** 이 달의 마감 행을 공유 잠금하고(있으면) 마감됐는지 준다. 오류 조정이 근거로 삼는 달이 그동안 해제되지 않게 한다. */
    boolean lockClosed(YearMonth period);

    /** 마감·해제를 차례로 한다. 앞 달·뒤 달 상태를 본 뒤 바뀌지 않게 마감·해제마다 먼저 부른다. */
    void lockClosingOrder();

    /** 이 달을 단독 잠금한다. 이 달 날짜로 진행 중인 처리가 끝날 때까지 기다린다. */
    void lockForClosing(YearMonth period);

    /** 이 달보다 뒤에 마감된 달이 있는지. 있으면 이 달을 해제할 수 없다(뒤 달부터 해제). */
    boolean anyClosedAfter(YearMonth period);

    /** 기준일이 {@code through} 이하인데 끝나지 않은(준비·진행 중·승인 대기) 실사 번호. 실사 번호 순서. */
    List<String> unfinishedCountNumbers(LocalDate through);

    /**
     * 그달 말일까지의 원장 합계를 재고 키(제품·위치·상태·소유)마다 스냅샷으로 넣는다. 0인 키는 넣지 않는다(INV-47).
     *
     * @return 넣은 행 수
     */
    int saveSnapshot(YearMonth period, int snapshotVersion);
}
