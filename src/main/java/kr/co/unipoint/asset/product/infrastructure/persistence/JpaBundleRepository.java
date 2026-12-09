package kr.co.unipoint.asset.product.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.product.domain.Bundle;
import kr.co.unipoint.asset.product.domain.BundleRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/** {@link BundleRepository}의 Spring Data 구현. 코드 겹침은 삭제된 행까지 봐야 해서 SQL로 쓴다({@code @SQLRestriction}을 피함). */
interface JpaBundleRepository extends JpaRepository<Bundle, UUID>, BundleRepository {

    @Override
    @Query(value = "SELECT EXISTS (SELECT 1 FROM product.bundles WHERE bundle_code = :bundleCode)", nativeQuery = true)
    boolean existsByBundleCode(String bundleCode);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM Bundle b WHERE b.id = :id")
    Optional<Bundle> findForUpdate(UUID id);
}
