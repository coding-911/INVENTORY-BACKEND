package kr.co.unipoint.asset.inventory.api;

import java.util.Optional;
import java.util.UUID;

/**
 * 배정이 검사에 쓰는 자사 창고 정상 재고 (INV-35·48). 구현은 inventory. 부르는 쪽 트랜잭션 안에서 부른다. 잠금 순서는 원장 쓰기와 같다(재고 행 → 장비). 화면
 * 조회(배정 가능 수량·장비)는 allocation 조회 SQL이 재고 테이블을 읽는다(모듈 의존 규칙 7).
 */
public interface AllocatableStock {

    /**
     * 그 제품·소유의 자사 창고 정상 재고 행을 모두 재고 키 순서로 잠그고 합을 준다. 그 행 중 하나라도 진행 중·승인 대기 실사 범위면 400 {@code
     * STOCK_COUNT_LOCKED}({@code details.countNos}).
     */
    int lockAvailable(OwnedProduct owned);

    /**
     * 장비가 자사 창고 정상 재고에 있으면 그 제품·소유의 재고 행({@link #lockAvailable})과 장비 행을 잠그고 자리를 준다. 없거나 그 자리가 아니면 빈 값.
     */
    Optional<StockedEquipment> lockEquipment(UUID equipmentId);

    /**
     * @param serialNo 미확인 장비면 null
     * @param availableQuantity 그 제품·소유의 자사 창고 정상 재고 합
     */
    record StockedEquipment(
            UUID equipmentId, String serialNo, OwnedProduct owned, UUID locationId, int availableQuantity) {}
}
