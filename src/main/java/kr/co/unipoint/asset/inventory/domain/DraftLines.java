package kr.co.unipoint.asset.inventory.domain;

import java.util.List;
import java.util.UUID;

/** 승인 대기 묶음의 요청 줄 저장소. 구현은 {@code infrastructure/persistence}. 넣기만 한다. */
public interface DraftLines {

    void save(UUID transactionId, List<DraftLine> lines);

    /** 줄 번호 순서. */
    List<DraftLine> find(UUID transactionId);
}
