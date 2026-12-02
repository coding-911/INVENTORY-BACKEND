package kr.co.unipoint.asset.product.infrastructure.persistence;

import java.util.UUID;
import kr.co.unipoint.asset.product.domain.Category;
import kr.co.unipoint.asset.product.domain.CategoryRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/** {@link CategoryRepository}의 Spring Data 구현. 코드 겹침은 삭제된 행까지 봐야 해서 SQL로 쓴다({@code @SQLRestriction}을 피함). */
interface JpaCategoryRepository extends JpaRepository<Category, UUID>, CategoryRepository {

    @Override
    @Query(value = "SELECT EXISTS (SELECT 1 FROM product.product_categories WHERE code = :code)", nativeQuery = true)
    boolean existsByCode(String code);
}
