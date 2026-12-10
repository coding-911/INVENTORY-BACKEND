package kr.co.unipoint.asset.admin.application;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 통합 변경 이력 조회. 구현은 {@code infrastructure/persistence}. */
public interface ChangeHistoryQueries {

    /** 바꾼 시각이 늦은 것부터. */
    Page<ChangeHistoryView> findPage(ChangeHistoryFilter filter, Pageable pageable);
}
