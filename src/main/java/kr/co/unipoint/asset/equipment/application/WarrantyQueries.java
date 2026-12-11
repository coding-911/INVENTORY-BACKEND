package kr.co.unipoint.asset.equipment.application;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.equipment.application.WarrantyView.WarrantyChange;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 보증 화면 조회. 구현은 {@code infrastructure/persistence}. */
public interface WarrantyQueries {

    /** 장비마다 한 줄(보증 행이 없으면 미확인). 변경 이력은 null. 정렬할 수 없는 항목이면 400 {@code VALIDATION_FAILED}. */
    Page<WarrantyView> findPage(WarrantyFilter filter, Pageable pageable);

    /** 장비가 없거나 입고 취소됐으면 빈 값. 변경 이력은 null. */
    Optional<WarrantyView> find(UUID equipmentId);

    /** 그 장비 보증의 날짜 변경 기록, 바꾼 시각이 늦은 것부터. */
    List<WarrantyChange> findChanges(UUID equipmentId);
}
