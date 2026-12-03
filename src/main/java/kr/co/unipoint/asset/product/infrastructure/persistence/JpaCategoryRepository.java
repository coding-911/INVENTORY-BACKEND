package kr.co.unipoint.asset.product.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.product.domain.Category;
import kr.co.unipoint.asset.product.domain.CategoryRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/** {@link CategoryRepository}의 Spring Data 구현. 코드 겹침은 삭제된 행까지 봐야 해서 SQL로 쓴다({@code @SQLRestriction}을 피함). */
interface JpaCategoryRepository extends JpaRepository<Category, UUID>, CategoryRepository {

    @Override
    @Query(value = "SELECT EXISTS (SELECT 1 FROM product.product_categories WHERE code = :code)", nativeQuery = true)
    boolean existsByCode(String code);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Category c WHERE c.id = :id")
    Optional<Category> findForUpdate(UUID id);

    @Override
    @Query(
            value = "SELECT is_active FROM product.product_categories WHERE id = :id AND deleted_at IS NULL FOR SHARE",
            nativeQuery = true)
    Optional<Boolean> lockActiveForProduct(UUID id);

    @Override
    @Query(value = "SELECT EXISTS (SELECT 1 FROM product.products WHERE category_id = :id)", nativeQuery = true)
    boolean isUsedByProduct(UUID id);
}
