package kr.co.unipoint.asset.admin.application;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 정합성 점검 결과 조회. 구현은 {@code infrastructure/persistence}. */
public interface IntegrityResultQueries {

    /** 마지막으로 걸린 시각이 늦은 것부터. */
    Page<IntegrityResultView> findPage(IntegrityResultFilter filter, Pageable pageable);
}
