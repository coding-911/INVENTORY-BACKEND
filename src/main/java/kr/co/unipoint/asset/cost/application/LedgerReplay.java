package kr.co.unipoint.asset.cost.application;

import java.time.LocalDate;
import java.util.List;
import java.util.function.Consumer;
import kr.co.unipoint.asset.cost.domain.MovingAverageBook.Movement;

/** 이동평균 장부에 넣을 원장 읽기(재고 원장 처리 규칙 14절). 확정된 자사 소유 행만 보고, 취소된 행과 취소 행은 처리가 없던 것으로 뺀다. */
public interface LedgerReplay {

    /** asOfDate까지의 자사 소유 원장 행을 처리 묶음마다(업무 날짜 → 확정 순) 넘긴다. 단가를 읽어 {@link Movement#price()}에 채운다. */
    void replay(LocalDate asOfDate, Consumer<List<Movement>> transactions);
}
