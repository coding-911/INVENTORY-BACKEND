package kr.co.unipoint.asset.loan.application;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 대차 이동 검사에 쓰는 조회. 원장 줄의 대차 품목({@code ledger_entries.loan_line_id})으로 장비가 어느 대차로 들어왔는지 본다. 취소된 줄과 취소 줄은 빼고 본다.
 * 구현은 {@code infrastructure/persistence}.
 */
public interface LoanMovementQueries {

    /** 그 중 이 대차 문서로 받은(차입 받기·대차에 연결한 초기 재고) 장비. */
    Set<UUID> receivedEquipment(UUID loanId, Collection<UUID> equipmentIds);

    /** 그 중 진행 중인 ③ 원물 반환 차입으로 받은 장비(INV-40). */
    Set<UUID> returnOriginalEquipment(Collection<UUID> equipmentIds);

    /**
     * 그 업체 소유 재고(모든 위치)와 진행 중인 ③ 원물 반환 차입에서 받고 아직 정산하지 않은 수량.
     *
     * @param held 업체 소유 재고 합
     * @param owed 진행 중인 ③ 차입 품목의 (받은 수량 − 정산 수량) 합
     */
    record Coverage(int held, int owed) {}

    Coverage returnOriginalCoverage(UUID partnerId, UUID productId);

    /** 고객사 현장의 그 업체 소유 재고와 진행 중인 ③ 차입의 (받은 수량 − 정산 수량) 합. 정산 방식 바꾸기가 본다(13.9). */
    Coverage siteCoverage(UUID partnerId, UUID productId);

    /** 이 대차로 받아 지금 고객사 현장에 임시 설치된(빌려준 업체 소유) 장비. */
    Set<UUID> installedEquipment(UUID loanId);

    /** 이 대차로 받았는데 지금 빌려준 업체 소유 재고(창고·수리처·고객사 현장)에 없는 장비(납품 등으로 나감). */
    Set<UUID> releasedEquipment(UUID loanId);

    /** 이 대차 품목을 연결한 확정된 차입 직납 회차가 있는지. */
    boolean hasDirectDelivery(UUID loanId);

    /** 이 대차의 활성 차입 상환 배정 수. */
    int activeRepayAllocations(UUID loanId);

    /** 대차 번호. 삭제된 문서도 준다. */
    Map<UUID, String> loanNos(Collection<UUID> loanIds);
}
