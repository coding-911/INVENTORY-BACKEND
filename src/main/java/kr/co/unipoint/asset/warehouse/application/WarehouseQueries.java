package kr.co.unipoint.asset.warehouse.application;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 창고·위치 화면 조회. 삭제된 창고·위치는 없는 것으로 본다. 구현은 {@code infrastructure/persistence}. */
public interface WarehouseQueries {

    /** 정렬할 수 없는 항목이면 400 {@code VALIDATION_FAILED}. */
    Page<WarehouseView> findWarehouses(WarehouseFilter filter, Pageable pageable);

    Optional<WarehouseView> findWarehouse(UUID id);

    /** 상대 업체 이름은 null, {@code hasHistory}는 false로 채운다(서비스가 채운다). 정렬할 수 없는 항목이면 400. */
    Page<LocationView> findLocations(LocationFilter filter, Pageable pageable);

    /** 상대 업체 이름은 null, {@code hasHistory}는 false로 채운다. */
    Optional<LocationView> findLocation(UUID id);
}
