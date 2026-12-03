package kr.co.unipoint.asset.equipment.application;

import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 장비 목록·상세 (API 목록 "장비 목록 (시리얼 찾기)", "장비 상세 (이력 포함)"). */
@Service
public class EquipmentService {

    private final EquipmentQueries queries;

    EquipmentService(EquipmentQueries queries) {
        this.queries = queries;
    }

    @Transactional(readOnly = true)
    public Page<EquipmentView> list(EquipmentFilter filter, Pageable pageable) {
        return queries.findPage(filter, pageable);
    }

    /** 이력을 날짜순으로 붙인다. 없으면 404. */
    @Transactional(readOnly = true)
    public EquipmentView get(UUID id) {
        EquipmentView view = queries.find(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return view.withEvents(queries.findEvents(id));
    }
}
