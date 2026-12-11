package kr.co.unipoint.asset.equipment.web;

import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.equipment.application.WarrantyFilter;
import kr.co.unipoint.asset.equipment.application.WarrantyService;
import kr.co.unipoint.asset.equipment.application.WarrantyUpdate;
import kr.co.unipoint.asset.equipment.domain.EquipmentStatus;
import kr.co.unipoint.asset.equipment.web.request.WarrantyUpdateRequest;
import kr.co.unipoint.asset.equipment.web.response.EquipmentResponseMapper;
import kr.co.unipoint.asset.equipment.web.response.WarrantyResponse;
import kr.co.unipoint.asset.user.api.LoginUser;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 보증 목록·상세·넣기·고치기 (API 목록 "보증 목록 (만료일·미확인 찾기)", "장비 보증 상세 (변경 이력 포함)", "장비 보증 넣기·고치기", #75·#95). 조회는 로그인한
 * 누구나, 넣기·고치기는 {@code STOCK_OPERATE}. 중복 요청 키는 받지 않는다(같은 값을 다시 보내면 version이 달라 409).
 */
@RestController
@RequestMapping("/api/v1/equipment")
class WarrantyController {

    private final WarrantyService warranties;
    private final EquipmentResponseMapper mapper;

    WarrantyController(WarrantyService warranties, EquipmentResponseMapper mapper) {
        this.warranties = warranties;
        this.mapper = mapper;
    }

    /**
     * 입고 취소된 것을 뺀 장비마다 한 줄. 보증 기록이 없으면 미확인({@code UNKNOWN}). 변경 이력({@code changes})은 없다.
     *
     * @param status 보증 상태 {@code CONFIRMED}·{@code UNKNOWN}
     * @param serialNo 시리얼에 들어 있는 글자. 3자 이상(1~2자면 400)
     * @param inherited true면 이어받은 보증만, false면 이어받지 않은 것만
     * @param equipmentStatus 장비 상태. 여러 개 가능
     * @param expiringWithinDays 만료 알림과 같은 목록: 납품 완료·임시 설치 장비 중 오늘부터 이 날수 안에 만료(0~366, 알림은 30)
     * @param pageable 정렬할 수 있는 항목: endDate, startDate, serialNo, itemCode, productName. 기본 endDate, itemCode, serialNo(빈
     *     만료일은 뒤)
     */
    @GetMapping("/warranty")
    ApiResponse<PageResponse<WarrantyResponse>> list(
            @RequestParam(required = false) WarrantyStatus status,
            @RequestParam(required = false) LocalDate endDateFrom,
            @RequestParam(required = false) LocalDate endDateTo,
            @RequestParam(required = false) UUID productId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) UUID deliveredPartnerId,
            @RequestParam(required = false) String serialNo,
            @RequestParam(required = false) Boolean inherited,
            @RequestParam(required = false) List<EquipmentStatus> equipmentStatus,
            @RequestParam(required = false) Integer expiringWithinDays,
            @ParameterObject Pageable pageable) {
        WarrantyFilter filter = new WarrantyFilter(
                status == null ? null : status.name(),
                endDateFrom,
                endDateTo,
                productId,
                projectId,
                deliveredPartnerId,
                serialNo,
                inherited,
                equipmentStatus,
                null,
                null);
        return ApiResponse.ok(PageResponse.from(
                warranties.list(filter, expiringWithinDays, pageable).map(mapper::toResponse)));
    }

    /** 변경 이력(바꾼 시각이 늦은 것부터)을 넣는다. 보증 기록이 없으면 미확인. 장비가 없거나 입고 취소됐으면 404. */
    @GetMapping("/{id}/warranty")
    ApiResponse<WarrantyResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(mapper.toResponse(warranties.get(id)));
    }

    /**
     * 보낸 값으로 바꾸고 변경 이력과 함께 돌려준다. 보증 기록이 없으면 만든다. 두 날짜가 다 있으면 확인됨, 하나라도 없으면 미확인. 만료일이 시작일보다 앞서면 400
     * {@code WARRANTY_DATE_ORDER}, 이미 넣은 날짜를 바꾸거나 지우는데 사유가 없으면 400 {@code VALIDATION_FAILED}. 장비가 없으면 404, version이
     * 다르면 409.
     */
    @PatchMapping("/{id}/warranty")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    ApiResponse<WarrantyResponse> update(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody WarrantyUpdateRequest request) {
        WarrantyUpdate update = new WarrantyUpdate(
                request.startDate(),
                request.endDate(),
                request.basis(),
                request.note(),
                request.reason(),
                request.version());
        return ApiResponse.ok(mapper.toResponse(warranties.update(id, update, user.id())));
    }

    /** 보증 상태. */
    enum WarrantyStatus {
        CONFIRMED,
        UNKNOWN
    }
}
