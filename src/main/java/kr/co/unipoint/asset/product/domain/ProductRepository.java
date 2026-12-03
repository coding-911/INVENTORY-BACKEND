package kr.co.unipoint.asset.product.domain;

import java.util.Optional;
import java.util.UUID;

/** 제품 저장소. 구현은 {@code infrastructure/persistence}. */
public interface ProductRepository {

    /** 삭제된 제품까지 본다(INV-79). */
    boolean existsByItemCode(String itemCode);

    /** 삭제된 것은 없다고 본다. */
    Optional<Product> findById(UUID id);

    /**
     * 고치기 전에 행을 잠그고 불러온다(FOR UPDATE). 재고 처리가 제품을 공유 잠금하므로, 이력·남은 재고를 본 뒤 바꾸는 사이에 첫 처리가 끼어들지 않는다.
     * 삭제된 것은 없다고 본다.
     */
    Optional<Product> findForUpdate(UUID id);

    Product saveAndFlush(Product product);
}
