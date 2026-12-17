package kr.co.unipoint.asset.product.application;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 품목군 화면 조회. 구현은 {@code infrastructure/persistence}. */
public interface CategoryQueries {

    /**
     * 삭제된 것은 뺀다.
     *
     * @param keyword 코드·이름에 들어 있는 글자(대소문자 무시). null이면 모두
     * @param active null이면 사용 중인 것과 중지된 것 모두
     */
    Page<CategoryView> findPage(String keyword, Boolean active, Pageable pageable);

    /** 삭제된 것은 없다고 본다. */
    Optional<CategoryView> findById(UUID id);

    /** 맨 뒤 순서. 삭제되지 않은 품목군의 가장 큰 순서 + 1, 하나도 없으면 1. 상한({@code Category.MAX_SORT_ORDER})을 넘지 않는다. */
    int nextSortOrder();
}
