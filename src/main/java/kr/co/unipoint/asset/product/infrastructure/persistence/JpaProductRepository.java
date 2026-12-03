package kr.co.unipoint.asset.product.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.product.domain.Product;
import kr.co.unipoint.asset.product.domain.ProductRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/** {@link ProductRepository}의 Spring Data 구현. Item Code 겹침은 삭제된 행까지 봐야 해서 SQL로 쓴다({@code @SQLRestriction}을 피함). */
interface JpaProductRepository extends JpaRepository<Product, UUID>, ProductRepository {

    @Override
    @Query(value = "SELECT EXISTS (SELECT 1 FROM product.products WHERE item_code = :itemCode)", nativeQuery = true)
    boolean existsByItemCode(String itemCode);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Product p WHERE p.id = :id")
    Optional<Product> findForUpdate(UUID id);
}
