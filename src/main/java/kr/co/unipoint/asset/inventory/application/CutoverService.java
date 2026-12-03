package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.SerialEquipments;
import kr.co.unipoint.asset.inventory.domain.Cutover;
import kr.co.unipoint.asset.inventory.domain.CutoverRepository;
import kr.co.unipoint.asset.inventory.domain.InventoryRecords;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 기준일 조회·정하기 (API 목록 "기준일 조회", "기준일 정하기", 확정 사항 #53, INV-58). 초기 재고를 넣기 전에 정한다. 초기 재고·기준일 이전 납품 장비가 있거나
 * 마감된 달이 있으면 잠겨 바꿀 수 없다. 미래 날짜도 정할 수 있다(초기 재고는 그날이 돼야 넣을 수 있다).
 */
@Service
public class CutoverService {

    private final CutoverRepository cutovers;
    private final InventoryRecords records;
    private final SerialEquipments equipments;
    private final InventoryQueries queries;

    CutoverService(
            CutoverRepository cutovers,
            InventoryRecords records,
            SerialEquipments equipments,
            InventoryQueries queries) {
        this.cutovers = cutovers;
        this.records = records;
        this.equipments = equipments;
        this.queries = queries;
    }

    @Transactional(readOnly = true)
    public CutoverView get() {
        return queries.findCutover().withLocked(locked());
    }

    /**
     * 검사 순서: version({@code VERSION_CONFLICT}) → 잠김({@code CUTOVER_LOCKED}). 행을 잠근 뒤 보므로 초기 재고를 넣는 중이면 끝날 때까지 기다린다.
     */
    @Transactional
    public CutoverView set(LocalDate cutoverDate, int version, UUID actorId) {
        Cutover cutover = cutovers.findForUpdate().orElseThrow(() -> new IllegalStateException("기준일 행이 없습니다(V14)"));
        cutover.checkVersion(version);
        if (locked()) {
            throw new BusinessException(ErrorCode.CUTOVER_LOCKED, null, "INV-58", null);
        }
        cutover.set(cutoverDate, actorId);
        cutovers.saveAndFlush(cutover);
        return queries.findCutover().withLocked(false);
    }

    private boolean locked() {
        return records.anyOpening() || records.anyClosed() || equipments.hasPreCutoverDelivery();
    }
}
