package kr.co.unipoint.asset.warehouse.application;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.partner.api.PartnerLookup;
import kr.co.unipoint.asset.warehouse.domain.Location;
import kr.co.unipoint.asset.warehouse.domain.Location.Placement;
import kr.co.unipoint.asset.warehouse.domain.LocationFields;
import kr.co.unipoint.asset.warehouse.domain.LocationRepository;
import kr.co.unipoint.asset.warehouse.domain.WarehouseRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 위치 목록·상세·등록·수정·삭제 (API 목록 "위치 …"). 자사 창고 위치와 외부 위치(수리처·대여처·고객사 현장)를 함께 다룬다. 권한은 컨트롤러가 본다.
 *
 * <p>이력 = 원장·현재 재고·실사·장비 중 하나라도 이 위치를 가리킴. 그 모듈들이 {@code LocationUsage}로 알려 준다.
 */
@Service
public class LocationService {

    private static final String CODE_UNIQUE = "ux_locations_location_code";

    private final LocationRepository locations;
    private final WarehouseRepository warehouses;
    private final WarehouseQueries queries;
    private final LocationUsages usages;
    private final PartnerLookup partners;

    LocationService(
            LocationRepository locations,
            WarehouseRepository warehouses,
            WarehouseQueries queries,
            LocationUsages usages,
            PartnerLookup partners) {
        this.locations = locations;
        this.warehouses = warehouses;
        this.queries = queries;
        this.usages = usages;
        this.partners = partners;
    }

    /** 삭제된 위치는 빼고 준다. 상대 업체 이름과 이력 여부는 한 페이지를 한 번에 묻는다. */
    @Transactional(readOnly = true)
    public Page<LocationView> list(LocationFilter filter, Pageable pageable) {
        Page<LocationView> page = queries.findLocations(filter, pageable);
        return new PageImpl<>(complete(page.getContent()), pageable, page.getTotalElements());
    }

    /** 없거나 삭제됐으면 404. */
    @Transactional(readOnly = true)
    public LocationView get(UUID id) {
        return read(id);
    }

    /**
     * 사용 중으로 등록한다. 검사 순서: 유형 규칙({@code LOCATION_TYPE_RULE}) → 위치 코드 겹침(삭제된 위치 포함, {@code LOCATION_CODE_DUPLICATE}) →
     * 창고·상대 업체(없으면 400 {@code VALIDATION_FAILED}, 사용 중지면 {@code LOCATION_WAREHOUSE_INACTIVE}·{@code
     * LOCATION_PARTNER_INACTIVE}).
     */
    @Transactional
    public LocationView create(LocationFields fields, UUID actorId) {
        Location location = Location.create(fields, actorId);
        checkCode(fields.locationCode());
        checkPlacement(location.placement());
        save(location);
        return read(location.id());
    }

    /**
     * 보낸 항목만 바꾼다. 검사 순서: 없음 404 → version → 유형 규칙 → 위치 코드 겹침 → 유형·창고·상대 업체를 바꾸면 이력({@code LOCATION_HAS_HISTORY})
     * → 새 창고·상대 업체. 재고가 남아 있어도 사용 중지할 수 있다(사용 중지한 위치는 새 처리의 도착지로 고를 수 없다).
     *
     * <p>검사는 엔티티를 바꾸기 전에 한다. 바꾼 뒤 SQL 조회를 부르면 바뀐 행이 먼저 DB에 쓰여 유니크 인덱스 오류가 검사 안에서 날 수 있다.
     */
    @Transactional
    public LocationView update(UUID id, int version, LocationFields fields, UUID actorId) {
        Location location = find(id);
        location.checkVersion(version);
        Placement before = location.placement();
        Placement after = location.placementAfter(fields);
        if (fields.locationCode() != null && !fields.locationCode().equals(location.locationCode())) {
            checkCode(fields.locationCode());
        }
        if (!before.equals(after)) {
            if (usages.hasHistory(id)) {
                throw new BusinessException(ErrorCode.LOCATION_HAS_HISTORY);
            }
            checkPlacement(new Placement(
                    after.locationType(),
                    Objects.equals(before.warehouseId(), after.warehouseId()) ? null : after.warehouseId(),
                    Objects.equals(before.partnerId(), after.partnerId()) ? null : after.partnerId()));
        }
        location.change(fields, actorId);
        save(location);
        return read(id);
    }

    /** 이력이 없는 위치만 소프트 삭제한다. 검사 순서: 없음 404 → version → 이력({@code LOCATION_HAS_HISTORY}). 위치 코드는 다시 쓸 수 없다. */
    @Transactional
    public void delete(UUID id, int version, UUID actorId) {
        Location location = find(id);
        location.checkVersion(version);
        if (usages.hasHistory(id)) {
            throw new BusinessException(ErrorCode.LOCATION_HAS_HISTORY);
        }
        location.delete(actorId);
        locations.saveAndFlush(location);
    }

    /** 고치기 전에 부른다. 행을 잠가 재고 처리(위치 공유 잠금)와 겹치지 않게 한다. */
    private Location find(UUID id) {
        return locations.findForUpdate(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private LocationView read(UUID id) {
        LocationView view = queries.findLocation(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return complete(List.of(view)).getFirst();
    }

    /** 상대 업체 이름(partner 모듈)과 이력 여부(위치를 가리키는 모듈들)를 채운다. */
    private List<LocationView> complete(List<LocationView> views) {
        Set<UUID> history =
                usages.withHistory(views.stream().map(LocationView::id).toList());
        Map<UUID, String> names = partners.namesOf(views.stream()
                .filter(v -> v.partner() != null)
                .map(v -> v.partner().id())
                .distinct()
                .toList());
        return views.stream()
                .map(v -> v.with(
                        v.partner() == null ? null : names.get(v.partner().id()), history.contains(v.id())))
                .toList();
    }

    private void checkCode(String code) {
        if (locations.existsByCode(code)) {
            throw new BusinessException(ErrorCode.LOCATION_CODE_DUPLICATE);
        }
    }

    /**
     * 새로 가리키는 창고·상대 업체(null이면 보지 않음)를 공유 잠금하고 사용 중인지 본다. 잠근 동안 창고·거래처 삭제가 기다리므로 지워지는 곳을 가리키게 되지
     * 않는다.
     */
    private void checkPlacement(Placement placement) {
        if (placement.warehouseId() != null) {
            boolean active = warehouses
                    .lockActiveForLocation(placement.warehouseId())
                    .orElseThrow(() -> BusinessException.invalidField("warehouseId", "NOT_FOUND", "없는 창고입니다"));
            if (!active) {
                throw new BusinessException(ErrorCode.LOCATION_WAREHOUSE_INACTIVE);
            }
        }
        if (placement.partnerId() != null) {
            boolean active = partners.lockActive(placement.partnerId())
                    .orElseThrow(() -> BusinessException.invalidField("partnerId", "NOT_FOUND", "없는 거래처입니다"));
            if (!active) {
                throw new BusinessException(ErrorCode.LOCATION_PARTNER_INACTIVE);
            }
        }
    }

    /** 같은 코드로 동시에 등록·변경하면 늦은 쪽이 유니크 인덱스에 막히고 같은 오류가 된다. */
    private void save(Location location) {
        try {
            locations.saveAndFlush(location);
        } catch (DataIntegrityViolationException e) {
            if (String.valueOf(e.getMostSpecificCause().getMessage()).contains(CODE_UNIQUE)) {
                throw new BusinessException(ErrorCode.LOCATION_CODE_DUPLICATE);
            }
            throw e;
        }
    }
}
