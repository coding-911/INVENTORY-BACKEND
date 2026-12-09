package kr.co.unipoint.asset.inventory.application;

import java.util.List;
import java.util.UUID;

/**
 * 폐기 요청 입력. 자사 창고 위치의 자사 소유 불량 재고만 폐기한다.
 *
 * @param reviewerId 승인자({@code APPROVE} 권한이 있는 사용 중인 계정)
 */
public record DisposalCommand(String reason, UUID reviewerId, String note, List<Line> lines) {

    public DisposalCommand {
        lines = List.copyOf(lines);
    }

    /** @param equipmentIds 시리얼 제품이면 폐기할 장비(수량만큼). 아니면 비운다 */
    public record Line(UUID productId, UUID locationId, int quantity, List<UUID> equipmentIds) {

        public Line {
            equipmentIds = equipmentIds == null ? List.of() : List.copyOf(equipmentIds);
        }
    }
}
