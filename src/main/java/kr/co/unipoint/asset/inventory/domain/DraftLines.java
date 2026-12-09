package kr.co.unipoint.asset.inventory.domain;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** 승인 대기 묶음의 요청 줄 저장소. 구현은 {@code infrastructure/persistence}. 넣기만 한다. */
public interface DraftLines {

    void save(UUID transactionId, List<DraftLine> lines);

    /** 줄 번호 순서. */
    List<DraftLine> find(UUID transactionId);

    /** 그 제품들의 아직 승인 대기(DRAFT)인 그 유형 묶음의 요청 줄. 제품 행을 잠근 뒤 부른다. */
    List<DraftLine> pending(TransactionType type, Collection<UUID> productIds);
}
