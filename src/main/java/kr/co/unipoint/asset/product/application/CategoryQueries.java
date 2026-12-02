package kr.co.unipoint.asset.product.application;

import java.util.List;

/** 품목군 화면 조회. 구현은 {@code infrastructure/persistence}. */
public interface CategoryQueries {

    /** 표시 순서(sortOrder) 순, 삭제된 것은 뺀다. {@code active}가 null이면 사용 중인 것과 중지된 것 모두. */
    List<CategoryView> findAll(Boolean active);
}
