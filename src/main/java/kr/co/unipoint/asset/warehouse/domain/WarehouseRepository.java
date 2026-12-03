package kr.co.unipoint.asset.warehouse.domain;

import java.util.Optional;
import java.util.UUID;

/** 창고 저장소. 구현은 {@code infrastructure/persistence}. */
public interface WarehouseRepository {

    /** 삭제된 것은 없다고 본다. */
    Optional<Warehouse> findById(UUID id);

    /** 삭제된 것은 없다고 본다. 행을 잠근다(PESSIMISTIC_WRITE). 창고 삭제에서 잡아 위치 등록과 겹치지 않게 한다. */
    Optional<Warehouse> findForUpdate(UUID id);

    /**
     * 위치 등록·창고 변경에서 창고 행을 공유 잠금(FOR SHARE)하고 사용 여부를 준다. 잠근 동안 창고 삭제가 기다리므로 지워지는 창고에 위치가 붙지 않는다. 없거나
     * 삭제됐으면 빈 값.
     */
    Optional<Boolean> lockActiveForLocation(UUID id);

    /** 삭제된 창고까지 본다. */
    boolean existsByCode(String warehouseCode);

    /** 이 창고에 위치가 있는지. 삭제된 위치도 센다(API 목록 "창고 삭제"). */
    boolean hasLocation(UUID id);

    Warehouse saveAndFlush(Warehouse warehouse);
}
