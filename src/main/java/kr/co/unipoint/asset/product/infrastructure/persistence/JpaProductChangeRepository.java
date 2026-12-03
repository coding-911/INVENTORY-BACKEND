package kr.co.unipoint.asset.product.infrastructure.persistence;

import java.util.UUID;
import kr.co.unipoint.asset.product.domain.ProductChange;
import kr.co.unipoint.asset.product.domain.ProductChangeRepository;
import org.springframework.data.jpa.repository.JpaRepository;

/** {@link ProductChangeRepository}의 Spring Data 구현. */
interface JpaProductChangeRepository extends JpaRepository<ProductChange, UUID>, ProductChangeRepository {}
