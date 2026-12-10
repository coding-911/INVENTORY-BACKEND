package kr.co.unipoint.asset.cost.application;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 금액 변경 이력 조회. 구현은 {@code infrastructure/persistence}. */
public interface CostChangeQueries {

    /** 바꾼 시각이 늦은 것부터. */
    Page<CostChangeView> findPage(CostChangeFilter filter, Pageable pageable);
}
