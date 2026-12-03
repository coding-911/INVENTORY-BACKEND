package kr.co.unipoint.asset.product.application;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 제품 화면 조회. 삭제된 제품은 없는 것으로 본다. {@code hasHistory}는 false로 채운다. 구현은 {@code infrastructure/persistence}. */
public interface ProductQueries {

    /** 정렬할 수 없는 항목이면 400 {@code VALIDATION_FAILED}. */
    Page<ProductView> findPage(ProductFilter filter, Pageable pageable);

    Optional<ProductView> findById(UUID id);

    /** 바꾼 시각 최신순 고정. {@code pageable}의 정렬은 보지 않는다. */
    Page<ProductChangeView.Row> findChanges(UUID productId, Pageable pageable);
}
