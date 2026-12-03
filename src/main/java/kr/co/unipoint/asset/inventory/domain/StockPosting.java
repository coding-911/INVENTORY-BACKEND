package kr.co.unipoint.asset.inventory.domain;

import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;

/**
 * 처리 묶음 하나가 재고 키마다 바꾸는 수량. 현재 재고 행을 잠근 뒤 바뀐 뒤의 재고가 음수가 되지 않는지(INV-03), 지난 날짜로 처리하면 그 날짜부터 오늘까지 날마다의
 * 마감 재고가 음수가 되지 않는지(INV-14) 본다.
 */
public final class StockPosting {

    private final SortedMap<StockKey, Integer> deltas = new TreeMap<>();

    public void add(StockKey key, int delta) {
        deltas.merge(key, delta, Integer::sum);
    }

    /** 재고 키 순서. 합해서 0이 된 키도 들어 있다(잠그기는 해야 한다). */
    public SortedMap<StockKey, Integer> deltas() {
        return Collections.unmodifiableSortedMap(deltas);
    }

    /** 줄어드는 키. 지난 날짜 검사는 이 키만 본다. */
    public Set<StockKey> decreasingKeys() {
        return deltas.entrySet().stream()
                .filter(e -> e.getValue() < 0)
                .map(Map.Entry::getKey)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    /**
     * 지금 재고에 더해도 음수가 되지 않는지 (INV-03). 처음 걸린 키로 400 {@code STOCK_INSUFFICIENT}, {@code details}에 재고 키와 지금 수량·요청
     * 수량.
     *
     * @param current 잠근 현재 재고. 없는 키는 0
     */
    public void checkAvailable(Map<StockKey, Integer> current) {
        for (Map.Entry<StockKey, Integer> e : deltas.entrySet()) {
            int now = current.getOrDefault(e.getKey(), 0);
            if (now + e.getValue() < 0) {
                Map<String, Object> details = keyDetails(e.getKey());
                details.put("quantity", now);
                details.put("requested", -e.getValue());
                throw new BusinessException(ErrorCode.STOCK_INSUFFICIENT, null, "INV-03", details);
            }
        }
    }

    /**
     * 지난 날짜 처리가 그 날짜부터 오늘까지 어느 날의 마감 재고도 음수로 만들지 않는지 (INV-14, 재고 원장 처리 규칙 9.2). 날짜 D의 마감 재고 = 지금 재고 − (D보다
     * 뒤 날짜 원장 수량 합). 처음 음수가 되는 날로 400 {@code STOCK_NEGATIVE_ON_PAST_DATE}, {@code details}에 재고 키와 날짜·그날 수량.
     *
     * @param current 잠근 현재 재고
     * @param later 줄어드는 키마다 처리 날짜보다 뒤 날짜의 원장 수량 합(날짜 오름차순)
     */
    public void checkPastDates(
            Map<StockKey, Integer> current, Map<StockKey, List<DailyDelta>> later, LocalDate businessDate) {
        for (StockKey key : decreasingKeys()) {
            List<DailyDelta> days = later.getOrDefault(key, List.of());
            int delta = deltas.get(key);
            // 처리 날짜의 마감 재고 = 지금 − 뒤 날짜 전부. 그 뒤로는 하루씩 그날 수량을 더해 간다
            int closing = current.getOrDefault(key, 0)
                    - days.stream().mapToInt(DailyDelta::quantity).sum();
            LocalDate date = businessDate;
            int index = 0;
            while (true) {
                if (closing + delta < 0) {
                    Map<String, Object> details = keyDetails(key);
                    details.put("date", date);
                    details.put("quantity", closing);
                    details.put("requested", -delta);
                    throw new BusinessException(ErrorCode.STOCK_NEGATIVE_ON_PAST_DATE, null, "INV-14", details);
                }
                if (index == days.size()) {
                    break;
                }
                closing += days.get(index).quantity();
                date = days.get(index).businessDate();
                index++;
            }
        }
    }

    private static Map<String, Object> keyDetails(StockKey key) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("productId", key.productId());
        details.put("locationId", key.locationId());
        details.put("stockCondition", key.condition());
        details.put("ownerType", key.ownerType());
        details.put("ownerPartnerId", key.ownerPartnerId());
        return details;
    }

    /** 한 재고 키의 하루 원장 수량 합. */
    public record DailyDelta(LocalDate businessDate, int quantity) {}
}
