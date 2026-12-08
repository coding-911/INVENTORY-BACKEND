package kr.co.unipoint.asset.delivery.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.delivery.domain.Delivery;
import kr.co.unipoint.asset.delivery.domain.DeliveryRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/** {@link DeliveryRepository}의 Spring Data 구현. */
interface JpaDeliveryRepository extends JpaRepository<Delivery, UUID>, DeliveryRepository {

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM Delivery d WHERE d.id = :id")
    Optional<Delivery> findForUpdate(UUID id);

    @Override
    @Query(value = "SELECT nextval('delivery.sq_deliveries_no')", nativeQuery = true)
    long nextNumber();
}
