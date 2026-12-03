package kr.co.unipoint.asset.inventory.domain;

import java.util.Comparator;
import java.util.Objects;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockCondition;

/**
 * 재고 키: 제품 × 위치 × 상태 × 소유 (INV-05). 현재 재고 행 하나가 키 하나다. 잠글 때는 이 순서(제품 → 위치 → 상태 → 소유 구분 → 소유 업체)로 잠가 처리끼리
 * 서로 기다리다 멈추는 일을 막는다.
 *
 * @param ownerPartnerId 타사 소유면 소유 업체, 자사면 null
 */
public record StockKey(
        UUID productId, UUID locationId, StockCondition condition, OwnerType ownerType, UUID ownerPartnerId)
        implements Comparable<StockKey> {

    private static final Comparator<StockKey> ORDER = Comparator.comparing(StockKey::productId)
            .thenComparing(StockKey::locationId)
            .thenComparing(StockKey::condition)
            .thenComparing(StockKey::ownerType)
            .thenComparing(StockKey::ownerPartnerId, Comparator.nullsFirst(Comparator.naturalOrder()));

    public StockKey {
        Objects.requireNonNull(productId);
        Objects.requireNonNull(locationId);
        Objects.requireNonNull(condition);
        Objects.requireNonNull(ownerType);
    }

    /**
     * 요청 줄의 소유 칸으로 키를 만든다. 자사인데 소유 업체가 있거나, 타사인데 소유 업체가 없으면 400 {@code VALIDATION_FAILED}({@code ck_stock_balances_3}과
     * 같은 규칙).
     *
     * @param field 오류를 붙일 요청 칸. 예: {@code lines[0].ownerPartnerId}
     */
    public static StockKey of(
            UUID productId,
            UUID locationId,
            StockCondition condition,
            OwnerType ownerType,
            UUID ownerPartnerId,
            String field) {
        if ((ownerType == OwnerType.OWN) != (ownerPartnerId == null)) {
            throw BusinessException.invalidField(field, "OWNER_RULE", "타사 소유는 소유 업체가 필요하고, 자사 소유는 소유 업체가 없습니다");
        }
        return new StockKey(productId, locationId, condition, ownerType, ownerPartnerId);
    }

    public StockKey atLocation(UUID otherLocationId) {
        return new StockKey(productId, otherLocationId, condition, ownerType, ownerPartnerId);
    }

    @Override
    public int compareTo(StockKey other) {
        return ORDER.compare(this, other);
    }
}
