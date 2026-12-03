package kr.co.unipoint.asset.product.domain;

import java.util.Optional;
import java.util.UUID;

/** 품목군 저장소. 구현은 {@code infrastructure/persistence}. */
public interface CategoryRepository {

    /** 삭제된 품목군까지 본다. */
    boolean existsByCode(String code);

    /** 삭제된 것은 없다고 본다. 행을 잠근다(PESSIMISTIC_WRITE). */
    Optional<Category> findForUpdate(UUID id);

    /** 이 품목군을 가리키는 제품이 있는지. 삭제된 제품도 센다. */
    boolean isUsedByProduct(UUID id);

    Category saveAndFlush(Category category);
}
