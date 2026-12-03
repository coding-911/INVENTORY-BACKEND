package kr.co.unipoint.asset.product.domain;

/** 제품 변경 이력 저장소. 쌓기만 한다. 구현은 {@code infrastructure/persistence}. */
public interface ProductChangeRepository {

    ProductChange save(ProductChange change);
}
