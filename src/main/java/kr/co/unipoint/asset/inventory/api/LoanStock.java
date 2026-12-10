package kr.co.unipoint.asset.inventory.api;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 재고 처리가 대차에 묻는 것 (docs/dev/directory-structure.md 5절 규칙 7). 원장은 inventory가 쓰고 대차 문서는 loan이 가지므로 inventory가 이 인터페이스를
 * 부르고 loan이 구현한다. 모두 호출하는 쪽 트랜잭션 안에서 부른다. 막히면 예외를 던지고 처리 전체가 저장되지 않는다.
 */
public interface LoanStock {

    /**
     * 대차에 연결한 초기 재고 (INV-60, #56·#86). 대차 문서를 잠그고(현재 재고 행보다 먼저) 줄마다 대차 품목이 맞는지 본 뒤 받은·내보낸 수량을 올린다. 차입이면
     * 빌려준 업체 소유로 자사 창고·수리처, 또는 ③ 원물 반환 방식이면 고객사 현장의 정상 재고, 대여면 자사 소유로 그 업체의 대여처 위치의 정상 재고여야 한다. 대차
     * 문서는 기준일 전 대차이고 진행 중이어야 한다.
     *
     * <p>오류: 없는 대차 품목 400({@code field} NOT_FOUND), 기준일 전 대차가 아니거나 진행 중이 아님 {@code LOAN_STATE_INVALID}, 제품·소유·위치가 대차와
     * 맞지 않음 400({@code field} LOAN_MISMATCH), 남은 수량 초과 {@code LOAN_EXCEEDS_REMAINING}.
     *
     * @return 대차 품목 id → 대차 문서 id
     */
    Map<UUID, UUID> linkOpening(List<OpeningLink> links);

    /**
     * 창고 출고·교체 대체품처럼 타사 소유 재고를 고객에게 영구로 내보낼 때 ③ 원물 반환 방식으로 빌린 것이 아닌지 본다(INV-40). 현재 재고를 바꾼 뒤 부른다. 시리얼
     * 장비는 그 장비를 받은 대차가 ③이면 막고, 수량 제품은 내보낸 뒤 그 업체 소유 재고(모든 위치)가 진행 중인 ③ 차입의 받고 아직 정산하지 않은 수량보다 적어지면
     * 막는다. 막히면 400 {@code LOAN_NO_PERMANENT_DELIVERY}({@code details}: 장비면 {@code equipmentIds}, 수량이면 {@code productId}·{@code
     * ownerPartnerId}).
     */
    void checkPermanentOut(List<ThirdPartyOut> lines);

    /**
     * 초기 재고 줄 하나.
     *
     * @param field 오류에 쓸 요청 필드 이름(예: {@code lines[0].loanLineId})
     * @param locationType 위치 유형({@code INTERNAL}·{@code REPAIR}·{@code LOAN_OUT}·{@code CUSTOMER_SITE})
     * @param locationPartnerId 외부 위치의 거래처. 자사 창고면 null
     */
    record OpeningLink(
            String field,
            UUID loanLineId,
            UUID productId,
            String locationType,
            UUID locationPartnerId,
            StockCondition stockCondition,
            OwnerType ownerType,
            UUID ownerPartnerId,
            int quantity) {}

    /**
     * 고객에게 영구로 내보내는 타사 소유 재고.
     *
     * @param equipmentIds 시리얼 제품이면 내보낸 장비. 아니면 비운다
     */
    record ThirdPartyOut(UUID productId, UUID ownerPartnerId, int quantity, List<UUID> equipmentIds) {

        public ThirdPartyOut {
            equipmentIds = equipmentIds == null ? List.of() : List.copyOf(equipmentIds);
        }
    }
}
