package kr.co.unipoint.asset.inventory.application;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.admin.api.ReviewRequests;
import kr.co.unipoint.asset.inventory.domain.LedgerEntry;
import kr.co.unipoint.asset.inventory.domain.StockCountItems;
import kr.co.unipoint.asset.inventory.domain.StockCountItems.Covered;
import kr.co.unipoint.asset.inventory.domain.StockCountStatus;
import kr.co.unipoint.asset.inventory.domain.StockKey;
import org.springframework.stereotype.Component;

/**
 * 실사 잠금 예외 처리(#31, {@code RECORD_CORRECT})를 실사에 반영한다. 처리가 진행 중·승인 대기 실사의 범위(자사 창고 위치)를 움직였으면, 그 실사의 장부
 * 수량을 처리 수량만큼 고치고 그 제품의 입력 수량을 비워 다시 세게 한다(#85, INV-48). 승인 대기였으면 승인 요청을 닫고 진행 중으로 돌린다.
 *
 * <p>실사를 시작할 때 범위의 재고 행을 잠그므로, 시작과 겹친 처리도 시작 뒤에 여기서 반영된다. 실사 조정 자체는 실사를 끝낸 뒤 쓰므로 여기에 걸리지 않는다.
 */
@Component
class CountRecount {

    private final StockCountItems items;
    private final ReviewRequests reviews;

    CountRecount(StockCountItems items, ReviewRequests reviews) {
        this.items = items;
        this.reviews = reviews;
    }

    void afterWrite(List<LedgerEntry> saved) {
        if (saved.isEmpty()) {
            return;
        }
        Map<StockKey, Integer> deltas = new LinkedHashMap<>();
        for (LedgerEntry entry : saved) {
            deltas.merge(entry.key(), entry.quantityDelta(), Integer::sum);
        }
        deltas.values().removeIf(delta -> delta == 0);
        List<Covered> covered = items.covering(deltas.keySet());
        if (covered.isEmpty()) {
            return;
        }
        UUID actorId = saved.getFirst().createdBy();
        Map<UUID, Set<UUID>> productsByCount = new LinkedHashMap<>();
        Set<UUID> inReview = new LinkedHashSet<>();
        for (Covered c : covered) {
            items.addToBook(c.countId(), c.key(), deltas.get(c.key()));
            productsByCount
                    .computeIfAbsent(c.countId(), id -> new LinkedHashSet<>())
                    .add(c.key().productId());
            if (c.status() == StockCountStatus.REVIEW) {
                inReview.add(c.countId());
            }
        }
        productsByCount.forEach(items::clearCounts);
        for (UUID countId : inReview) {
            reviews.withdraw(
                    ReviewRequests.COUNT_DIFFERENCE,
                    ReviewRequests.TARGET_STOCK_COUNT,
                    countId,
                    "실사 중 예외 처리로 다시 셉니다",
                    actorId);
            items.reopen(countId);
        }
    }
}
