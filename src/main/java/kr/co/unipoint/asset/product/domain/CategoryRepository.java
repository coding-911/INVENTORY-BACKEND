package kr.co.unipoint.asset.product.domain;

import java.util.Optional;
import java.util.UUID;

/** 품목군 저장소. 구현은 {@code infrastructure/persistence}. */
public interface CategoryRepository {

    /** 삭제된 품목군까지 본다. */
    boolean existsByCode(String code);

    /** 삭제된 것은 없다고 본다. 행을 잠근다(PESSIMISTIC_WRITE). */
    Optional<Category> findForUpdate(UUID id);

    /**
     * 제품 등록·품목군 변경·다시 사용에서 품목군 행을 공유 잠금(FOR SHARE)하고 사용 여부를 준다. 잠근 동안 품목군 삭제가 기다리므로 지워지는 품목군에
     * 제품이 붙지 않는다. 없거나 삭제됐으면 빈 값.
     */
    Optional<Boolean> lockActiveForProduct(UUID id);

    /** 이 품목군을 가리키는 제품이 있는지. 삭제된 제품도 센다. */
    boolean isUsedByProduct(UUID id);

    Category saveAndFlush(Category category);
}
