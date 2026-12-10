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

    /** 대차 번호. 삭제된 문서도 준다. */
    Map<UUID, String> loanNos(Collection<UUID> loanIds);
}
