package kr.co.unipoint.asset.cost.application;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import kr.co.unipoint.asset.cost.domain.CostChange;

/** 한 요청에서 바뀐 금액 항목을 모아 {@code cost_changes} 줄로 만든다 (#91, INV-83). */
final class CostChangeLog {

    private final String targetType;
    private final String reason;
    private final UUID actorId;
    private final List<CostChange> entries = new ArrayList<>();

    CostChangeLog(String targetType, String reason, UUID actorId) {
        this.targetType = targetType;
        this.reason = reason;
        this.actorId = actorId;
    }

    /**
     * 항목마다 값이 다르면 한 줄. 단가를 처음 넣거나 비울 때는 없던(없어지는) 쪽과 비교하므로, 기본값(원화·환율 1·기본 귀속 기준)인 항목은 남기지 않는다.
     *
     * @param before 바꾸기 전 항목 → 값. 단가가 없었으면 null
     * @param after 바꾼 뒤. 비웠으면 null
     */
    void diff(UUID targetId, Map<String, String> before, Map<String, String> after, Map<String, String> defaults) {
        Map<String, String> fields = before != null ? before : after;
        for (String field : fields.keySet()) {
            String oldValue = before == null ? null : before.get(field);
            String newValue = after == null ? null : after.get(field);
            if (Objects.equals(oldValue, newValue)) {
                continue;
            }
            if (before == null && Objects.equals(newValue, defaults.get(field))) {
                continue;
            }
            if (after == null && Objects.equals(oldValue, defaults.get(field))) {
                continue;
            }
            entries.add(new CostChange(targetType, targetId, field, oldValue, newValue, reason, actorId));
        }
    }

    List<CostChange> entries() {
        return entries;
    }

    /** 이력에 남기는 금액 표기: 끝의 0을 뺀 일반 표기(예: {@code 1500}, {@code 0.25}). */
    static String plain(BigDecimal value) {
        return value == null ? null : value.stripTrailingZeros().toPlainString();
    }

    static String text(Object value) {
        return value == null ? null : value.toString();
    }
}
