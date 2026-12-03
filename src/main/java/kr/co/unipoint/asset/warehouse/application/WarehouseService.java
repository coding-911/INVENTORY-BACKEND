package kr.co.unipoint.asset.warehouse.application;

import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.warehouse.domain.Warehouse;
import kr.co.unipoint.asset.warehouse.domain.WarehouseFields;
import kr.co.unipoint.asset.warehouse.domain.WarehouseRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 창고 목록·상세·등록·수정·삭제 (API 목록 "창고 …"). 권한은 컨트롤러가 본다. */
@Service
public class WarehouseService {

    private static final String CODE_UNIQUE = "ux_warehouses_warehouse_code";

    private final WarehouseRepository warehouses;
    private final WarehouseQueries queries;

    WarehouseService(WarehouseRepository warehouses, WarehouseQueries queries) {
        this.warehouses = warehouses;
        this.queries = queries;
    }

    /** 삭제된 창고는 빼고 준다. */
    @Transactional(readOnly = true)
    public Page<WarehouseView> list(WarehouseFilter filter, Pageable pageable) {
        return queries.findWarehouses(filter, pageable);
    }

    /** 없거나 삭제됐으면 404. */
    @Transactional(readOnly = true)
    public WarehouseView get(UUID id) {
        return read(id);
    }

    /** 사용 중으로 등록한다. 창고 코드가 겹치면(삭제된 창고 포함) {@code WAREHOUSE_CODE_DUPLICATE}. */
    @Transactional
    public WarehouseView create(WarehouseFields fields, UUID actorId) {
        checkCode(fields.warehouseCode());
        Warehouse warehouse = Warehouse.create(fields, actorId);
        save(warehouse);
        return read(warehouse.id());
    }

    /**
     * 보낸 항목만 바꾼다. 검사 순서: 없음 404 → version → 창고 코드 겹침. 지금과 같은 코드는 바꾸지 않은 것으로 본다. 사용 중지하면 그 창고에 새 위치를
     * 만들 수 없다. 이미 있는 위치와 재고는 그대로다.
     */
    @Transactional
    public WarehouseView update(UUID id, int version, WarehouseFields fields, UUID actorId) {
        Warehouse warehouse = find(id);
        warehouse.checkVersion(version);
        if (fields.warehouseCode() != null && !fields.warehouseCode().equals(warehouse.warehouseCode())) {
            checkCode(fields.warehouseCode());
        }
        warehouse.change(fields, actorId);
        save(warehouse);
        return read(id);
    }

    /**
     * 위치가 하나도 없는 창고만(삭제된 위치는 세지 않는다) 소프트 삭제한다. 검사 순서: 없음 404 → version → 위치({@code WAREHOUSE_IN_USE}). 행을 잠가 위치
     * 등록(창고 공유 잠금)과 겹치지 않게 한다. 창고 코드는 다시 쓸 수 없다.
     */
    @Transactional
    public void delete(UUID id, int version, UUID actorId) {
        Warehouse warehouse =
                warehouses.findForUpdate(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        warehouse.checkVersion(version);
        if (warehouses.hasLocation(id)) {
            throw new BusinessException(ErrorCode.WAREHOUSE_IN_USE);
        }
        warehouse.delete(actorId);
        warehouses.saveAndFlush(warehouse);
    }

    private Warehouse find(UUID id) {
        return warehouses.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private WarehouseView read(UUID id) {
        return queries.findWarehouse(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private void checkCode(String code) {
        if (warehouses.existsByCode(code)) {
            throw new BusinessException(ErrorCode.WAREHOUSE_CODE_DUPLICATE);
        }
    }

    /** 같은 코드로 동시에 등록·변경하면 늦은 쪽이 유니크 인덱스에 막히고 같은 오류가 된다. */
    private void save(Warehouse warehouse) {
        try {
            warehouses.saveAndFlush(warehouse);
        } catch (DataIntegrityViolationException e) {
            if (String.valueOf(e.getMostSpecificCause().getMessage()).contains(CODE_UNIQUE)) {
                throw new BusinessException(ErrorCode.WAREHOUSE_CODE_DUPLICATE);
            }
            throw e;
        }
    }
}
