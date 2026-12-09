package kr.co.unipoint.asset.delivery.infrastructure.persistence;

import java.util.UUID;
import kr.co.unipoint.asset.delivery.domain.DeliveryReturn;
import kr.co.unipoint.asset.delivery.domain.DeliveryReturnRepository;
import org.springframework.data.jpa.repository.JpaRepository;

/** {@link DeliveryReturnRepository}의 Spring Data 구현. */
interface JpaDeliveryReturnRepository extends JpaRepository<DeliveryReturn, UUID>, DeliveryReturnRepository {}
