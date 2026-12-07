package kr.co.unipoint.asset.product.api;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * "이 제품을 쓰는 곳이 있나" 확인 인터페이스 (docs/dev/directory-structure.md 5절 규칙 7). 제품을 가리키는 기록을 가진 모듈(원장·거래 품목·장비·대차
 * 품목·배정·구성 묶음)이 구현하고, product는 구현 전부를 모아 부른다. 구현이 없는 모듈은 이력도 남은 양도 없는 것으로 본다.
 */
public interface ProductUsage {

    /**
     * 주어진 제품 중 이 모듈의 기록이 가리키는 것. 제품 응답의 {@code hasHistory}, 삭제·Item Code 변경·시리얼 관리 변경 가능 여부에 쓴다(API 목록
     * "제품 수정", "제품 삭제"). 삭제된 거래 문서·대차 문서의 품목은 세지 않는다(INV-79).
     */
    Set<UUID> withHistory(Collection<UUID> productIds);

    /**
     * 이 품목군들을 범위로 잡은 진행 중·승인 대기 실사의 번호. 있으면 제품의 품목군을 바꿀 수 없다(INV-48: 바꾸면 실사 범위에 제품이 들고 나서 장부가 어긋난다).
     * 실사를 맡은 모듈만 구현한다.
     */
    default List<String> countingCategories(Collection<UUID> categoryIds) {
        return List.of();
    }

    /** 사용 중지를 막는 남은 양 중 이 모듈이 맡은 항목(INV-71). 맡은 항목이 없으면 기본값. */
    default ProductOpenUsage openUsage(UUID productId) {
        return ProductOpenUsage.NONE;
    }
}
