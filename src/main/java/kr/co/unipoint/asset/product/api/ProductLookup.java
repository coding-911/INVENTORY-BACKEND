package kr.co.unipoint.asset.product.api;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** 재고 처리가 제품을 가리킬 때 쓰는 조회 (docs/dev/directory-structure.md 5절 규칙 7: 업무 검사·잠금은 그 모듈의 api로). 구현은 product. */
public interface ProductLookup {

    /**
     * 제품 행을 id 순서로 공유 잠금(FOR SHARE)하고 처리에 필요한 값을 준다. 잠근 동안 제품의 사용 중지·삭제·시리얼 관리 변경이 기다리므로, 확인한 값이 처리가
     * 끝날 때까지 그대로다. 호출하는 쪽 트랜잭션 안에서 불러야 한다. 없거나 삭제된 id는 결과에 없다.
     */
    Map<UUID, ProductSnapshot> lockForStock(Collection<UUID> ids);

    /** 품목군의 제품 id(삭제되지 않은 것, 사용 중지 포함). 품목군이 없거나 삭제됐으면 빈 값. 실사 범위를 품목군으로 고를 때 제품으로 펼친다. */
    Optional<List<UUID>> productsOf(UUID categoryId);
}
