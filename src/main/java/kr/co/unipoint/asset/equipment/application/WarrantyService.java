package kr.co.unipoint.asset.equipment.application;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.equipment.domain.Equipment;
import kr.co.unipoint.asset.equipment.domain.EquipmentRepository;
import kr.co.unipoint.asset.equipment.domain.EquipmentStatus;
import kr.co.unipoint.asset.equipment.domain.Warranties;
import kr.co.unipoint.asset.equipment.domain.WarrantyBasis;
import kr.co.unipoint.asset.equipment.domain.WarrantyRecord;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 보증 목록·상세·넣기·고치기 (API 목록 "보증 목록", "장비 보증 상세", "장비 보증 넣기·고치기", 확정 사항 #75·#95, INV-25·INV-69). 승계는 교체·다른 시리얼
 * 수리 받기가 {@link Warranties}로 만든다.
 */
@Service
public class WarrantyService {

    /** 보증 목록 {@code expiringWithinDays}의 최댓값(1년). */
    static final int MAX_EXPIRING_DAYS = 366;

    private final Clock clock;
    private final WarrantyQueries queries;
    private final EquipmentRepository equipment;
    private final Warranties warranties;

    WarrantyService(Clock clock, WarrantyQueries queries, EquipmentRepository equipment, Warranties warranties) {
        this.clock = clock;
        this.queries = queries;
        this.equipment = equipment;
        this.warranties = warranties;
    }

    /**
     * @param expiringWithinDays 있으면 만료 알림과 같은 목록: 납품 완료·임시 설치 장비 중 오늘부터 이 날수 안에 만료되는 보증. 0~366이 아니면 400
     */
    @Transactional(readOnly = true)
    public Page<WarrantyView> list(WarrantyFilter filter, Integer expiringWithinDays, Pageable pageable) {
        if (expiringWithinDays != null) {
            if (expiringWithinDays < 0 || expiringWithinDays > MAX_EXPIRING_DAYS) {
                throw BusinessException.invalidField(
                        "expiringWithinDays", "RANGE", "만료까지 남은 날은 0~" + MAX_EXPIRING_DAYS + "일로 넣어 주세요");
            }
            LocalDate today = LocalDate.now(clock);
            filter = new WarrantyFilter(
                    filter.status(),
                    filter.endDateFrom(),
                    filter.endDateTo(),
                    filter.productId(),
                    filter.projectId(),
                    filter.deliveredPartnerId(),
                    filter.serialNo(),
                    filter.inherited(),
                    filter.equipmentStatuses(),
                    today,
                    today.plusDays(expiringWithinDays));
        }
        return queries.findPage(filter, pageable);
    }

    /** 변경 이력을 붙인다. 보증 행이 없으면 미확인. 장비가 없거나 입고 취소됐으면 404. */
    @Transactional(readOnly = true)
    public WarrantyView get(UUID equipmentId) {
        WarrantyView view = queries.find(equipmentId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return view.withChanges(queries.findChanges(equipmentId));
    }

    /**
     * 보증을 넣거나 고친다. 행이 없으면 만든다. 두 날짜가 다 있으면 확인됨, 하나라도 없으면 미확인. 날짜가 바뀌면 보증 변경 이력에 남긴다(처음 채울 때도). 이어받은
     * 보증을 고쳐도 원래 장비의 보증은 그대로다. 만료일이 바뀌면 만료 알림은 새 만료일로 다시 간다(#95).
     *
     * <p>검사 순서: 장비(없음·입고 취소 404) → version(409) → 날짜 순서({@code WARRANTY_DATE_ORDER}) → 사유(이미 넣은 날짜를 바꾸거나 지울 때, 400
     * {@code VALIDATION_FAILED}).
     */
    @Transactional
    public WarrantyView update(UUID equipmentId, WarrantyUpdate update, UUID actorId) {
        // 장비 행을 먼저 잠가 같은 장비의 첫 넣기가 겹치지 않게 한다.
        Equipment target = equipment
                .findForUpdate(equipmentId)
                .filter(e -> e.status() != EquipmentStatus.RECEIPT_CANCELLED)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        WarrantyRecord current = warranties.findForUpdate(target.id()).orElse(null);
        Integer currentVersion = current == null ? null : current.version();
        if (!Objects.equals(currentVersion, update.version())) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
        LocalDate start = update.startDate();
        LocalDate end = update.endDate();
        if (start != null && end != null && end.isBefore(start)) {
            throw new BusinessException(ErrorCode.WARRANTY_DATE_ORDER);
        }
        String reason = blankToNull(update.reason());
        if (current != null && current.changesEnteredDate(start, end) && reason == null) {
            throw BusinessException.invalidField("reason", "REQUIRED", "이미 넣은 보증 날짜를 바꾸거나 지우려면 사유를 넣어 주세요");
        }
        String status = WarrantyRecord.statusOf(start, end);
        String basis = (update.basis() == null ? WarrantyBasis.DELIVERY : update.basis()).name();
        String note = blankToNull(update.note());
        if (current == null) {
            UUID id = warranties.insert(target.id(), status, start, end, basis, note, actorId);
            if (start != null || end != null) {
                warranties.recordChange(id, null, null, start, end, reason, actorId);
            }
        } else {
            warranties.update(current.id(), status, start, end, basis, note, actorId);
            if (current.datesChange(start, end)) {
                warranties.recordChange(
                        current.id(), current.startDate(), current.endDate(), start, end, reason, actorId);
            }
        }
        return get(target.id());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
