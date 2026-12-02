package kr.co.unipoint.asset.product.domain;

/** 품목군 저장소. 구현은 {@code infrastructure/persistence}. */
public interface CategoryRepository {

    /** 삭제된 품목군까지 본다. */
    boolean existsByCode(String code);

    Category saveAndFlush(Category category);
}
