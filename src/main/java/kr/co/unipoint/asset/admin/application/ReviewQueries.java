package kr.co.unipoint.asset.admin.application;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 승인·확인 대기함 조회. 구현은 {@code infrastructure/persistence}. */
public interface ReviewQueries {

    /** 정렬할 수 없는 항목이면 400 {@code VALIDATION_FAILED}. */
    Page<ReviewView> findPage(ReviewFilter filter, Pageable pageable);

    Optional<ReviewView> findById(UUID id);
}
