package kr.co.unipoint.asset.project.api;

import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;

/**
 * 귀속월이 마감된 거래 품목 단가(#103, INV-85). 문서 일자·품목 수량을 바꾸거나 품목을 빼거나 문서를 취소·삭제하면 그 단가로 계산한 금액이 바뀌므로 project가
 * 막는다. 구현은 cost. 본 달을 공유 잠금해 검사 뒤 그 달이 마감되지 않게 한다. 호출하는 쪽 트랜잭션 안에서 부른다.
 */
public interface LinePriceLocks {

    /** 이 문서 품목 중 단가의 귀속월이 마감된 품목. */
    Set<UUID> lockedLines(UUID documentId);

    /** 문서 일자를 귀속 기준으로 쓰는 단가가 있고, 지금 문서 일자나 새 문서 일자의 달이 마감됐는지. */
    boolean documentDateLocked(UUID documentId, LocalDate newDate);
}
