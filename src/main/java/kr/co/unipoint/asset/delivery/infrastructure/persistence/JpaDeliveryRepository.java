package kr.co.unipoint.asset.delivery.infrastructure.persistence;

import java.util.UUID;
import kr.co.unipoint.asset.delivery.domain.Delivery;
import kr.co.unipoint.asset.delivery.domain.DeliveryRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/** {@link DeliveryRepository}의 Spring Data 구현. */
interface JpaDeliveryRepository extends JpaRepository<Delivery, UUID>, DeliveryRepository {

    @Override
    @Query(value = "SELECT nextval('delivery.sq_deliveries_no')", nativeQuery = true)
    long nextNumber();
}
