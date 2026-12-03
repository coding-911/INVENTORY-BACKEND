package kr.co.unipoint.asset.warehouse.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.warehouse.domain.Location;
import kr.co.unipoint.asset.warehouse.domain.LocationRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/** {@link LocationRepository}의 Spring Data 구현. 삭제된 행까지 보는 검사는 SQL로 쓴다({@code @SQLRestriction}을 피함). */
interface JpaLocationRepository extends JpaRepository<Location, UUID>, LocationRepository {

    @Override
    @Query(
            value = "SELECT EXISTS (SELECT 1 FROM warehouse.locations WHERE location_code = :locationCode)",
            nativeQuery = true)
    boolean existsByCode(String locationCode);

    @Override
    @Query(
            value =
                    "SELECT EXISTS (SELECT 1 FROM warehouse.locations WHERE partner_id = :partnerId AND deleted_at IS NULL)",
            nativeQuery = true)
    boolean existsByPartner(UUID partnerId);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT l FROM Location l WHERE l.id = :id")
    Optional<Location> findForUpdate(UUID id);
}
