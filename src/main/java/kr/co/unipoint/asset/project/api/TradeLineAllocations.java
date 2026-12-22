package kr.co.unipoint.asset.project.api;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 거래 품목·프로젝트에 걸린 배정 (재고 원장 처리 규칙 #88, INV-66). project가 문서를 취소·수정하거나 품목 잔량을 마감하거나 프로젝트를 끝낼 때 묻는다.
 * allocation이 구현한다(모듈 의존 규칙 7). 구현이 없으면 배정이 없는 것으로 본다. 모두 부르는 쪽 트랜잭션 안에서 부른다.
 */
public interface TradeLineAllocations {

    /** 이 품목들을 출처로 한 활성 배정이 있는지. 있으면 문서를 취소할 수 없다. */
    boolean anyActive(Collection<UUID> tradeLineIds);

    /** 품목마다 활성 예정 배정의 남은 수량 합. 없는 품목은 결과에 없다. 품목 수량은 처리된 수량 + 이 값보다 줄일 수 없다. */
    Map<UUID, Integer> plannedByLine(Collection<UUID> tradeLineIds);

    /**
     * 잔량이 마감된 품목의 활성 예정 배정을 풀고 배정한 사람에게 알린다(#88 ⑤).
     *
     * @param transactionId 입고 중 마감이면 그 입고 묶음(처리 상세에 풀린 배정이 보인다), 아니면 null
     * @return 풀린 배정
     */
    List<ReleasedAllocation> releaseForClosedLine(UUID tradeLineId, UUID transactionId, UUID actorId);

    /** 그 프로젝트에 활성 배정이 있는지. 있으면 완료·취소할 수 없다. */
    boolean anyActiveInProject(UUID projectId);

    /**
     * @param loanDocumentId 차입 상환 배정만
     * @param unit 제품 단위(예: EA)
     * @param quantity 풀린 수량
     */
    record ReleasedAllocation(
            UUID id,
            UUID projectId,
            String projectCode,
            String projectName,
            UUID loanDocumentId,
            String loanNo,
            UUID productId,
            String itemCode,
            String productName,
            String unit,
            int quantity) {}
}
