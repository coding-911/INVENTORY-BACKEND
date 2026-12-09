package kr.co.unipoint.asset.inventory.application;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.product.api.ProductSnapshot;

/** 요청 줄의 시리얼 장비 수 검사 (INV-23). 수리 보내기·받기·폐기가 같이 쓴다. */
final class SerialLines {

    private SerialLines() {}

    /**
     * 시리얼 제품은 수량만큼 장비를 고른다({@code SERIAL_COUNT_MISMATCH}). 한 요청에서 같은 장비를 두 번 고를 수 없다(400 {@code DUPLICATE}). 시리얼
     * 제품이 아니면 장비를 고르지 않는다(400 {@code NOT_SERIAL_MANAGED}).
     *
     * @param field 장비 칸 이름(예: {@code lines[0].equipmentIds})
     */
    static void check(
            ProductSnapshot product, List<UUID> equipmentIds, int quantity, int index, String field, Set<UUID> seen) {
        if (!product.serialManaged()) {
            if (!equipmentIds.isEmpty()) {
                throw BusinessException.invalidField(field, "NOT_SERIAL_MANAGED", "시리얼 관리 제품이 아닙니다");
            }
            return;
        }
        if (equipmentIds.size() != quantity) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("line", index);
            details.put("quantity", quantity);
            details.put("serialCount", equipmentIds.size());
            throw new BusinessException(ErrorCode.SERIAL_COUNT_MISMATCH, null, "INV-23", details);
        }
        for (UUID equipmentId : equipmentIds) {
            if (!seen.add(equipmentId)) {
                throw BusinessException.invalidField(field, "DUPLICATE", "같은 장비를 두 번 골랐습니다");
            }
        }
    }
}
