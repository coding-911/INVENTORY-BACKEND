package kr.co.unipoint.asset.project.api;

import java.util.Collection;
import java.util.UUID;

/**
 * 거래 품목을 출처로 한 배정(발주 예정 배정, 재고 원장 처리 규칙 #88). project가 문서를 취소하거나 품목 잔량을 마감할 때 묻는다. allocation이 구현한다(모듈 의존 규칙
 * 7). 구현이 없으면 배정이 없는 것으로 본다. 모두 부르는 쪽 트랜잭션 안에서 부른다.
 */
public interface TradeLineAllocations {

    /** 이 품목들을 출처로 한 활성 배정이 있는지. 있으면 문서를 취소할 수 없다. */
    boolean anyActive(Collection<UUID> tradeLineIds);

    /** 잔량이 마감된 품목의 활성 발주 예정 배정을 풀고 배정 담당에게 알린다(#88). */
    void releaseForClosedLine(UUID tradeLineId, UUID actorId);
}
