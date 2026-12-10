package kr.co.unipoint.asset.cost.domain;

import java.util.List;

/** 금액 변경 이력 저장소. 구현은 {@code infrastructure/persistence}. */
public interface CostChanges {

    void saveAll(List<CostChange> changes);
}
