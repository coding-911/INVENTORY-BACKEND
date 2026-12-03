package kr.co.unipoint.asset.product.domain;

import java.util.Optional;
import java.util.UUID;

/** 제품 저장소. 구현은 {@code infrastructure/persistence}. */
public interface ProductRepository {

    /** 삭제된 제품까지 본다(INV-79). */
    boolean existsByItemCode(String itemCode);

    /** 삭제된 것은 없다고 본다. */
    Optional<Product> findById(UUID id);

    Product saveAndFlush(Product product);
}
