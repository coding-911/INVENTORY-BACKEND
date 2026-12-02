package kr.co.unipoint.asset.product.application;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 품목군 화면 조회. 구현은 {@code infrastructure/persistence}. */
public interface CategoryQueries {

    /** 표시 순서(sortOrder) 순, 삭제된 것은 뺀다. {@code active}가 null이면 사용 중인 것과 중지된 것 모두. */
    List<CategoryView> findAll(Boolean active);

    /** 삭제된 것은 없다고 본다. */
    Optional<CategoryView> findById(UUID id);

    /** 맨 뒤 순서. 삭제되지 않은 품목군의 가장 큰 순서 + 1, 하나도 없으면 1. */
    int nextSortOrder();
}
