package kr.co.unipoint.asset.equipment.web;

import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.equipment.application.EquipmentFilter;
import kr.co.unipoint.asset.equipment.application.EquipmentService;
import kr.co.unipoint.asset.equipment.domain.EquipmentStatus;
import kr.co.unipoint.asset.equipment.domain.OriginType;
import kr.co.unipoint.asset.equipment.domain.SerialStatus;
import kr.co.unipoint.asset.equipment.web.response.EquipmentResponse;
import kr.co.unipoint.asset.equipment.web.response.EquipmentResponseMapper;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 장비 목록·상세 (API 목록 "장비 목록 (시리얼 찾기)", "장비 상세 (이력 포함)"). 로그인한 누구나. */
@RestController
@RequestMapping("/api/v1/equipment")
class EquipmentController {

    private final EquipmentService equipmentService;
    private final EquipmentResponseMapper mapper;

    EquipmentController(EquipmentService equipmentService, EquipmentResponseMapper mapper) {
        this.equipmentService = equipmentService;
        this.mapper = mapper;
    }

    /**
     * 이력({@code events}) 없이 준다.
     *
     * @param serialNo 시리얼에 들어 있는 글자. 3자 이상(1~2자면 400)
     * @param status 여러 개 가능
     * @param locationId 현재 위치
     * @param pageable 정렬할 수 있는 항목: serialNo, itemCode, productName, status, lastEventDate. 기본 itemCode, serialNo
     */
    @GetMapping
    ApiResponse<PageResponse<EquipmentResponse>> list(
            @RequestParam(required = false) String serialNo,
            @RequestParam(required = false) UUID productId,
            @RequestParam(required = false) List<EquipmentStatus> status,
            @RequestParam(required = false) SerialStatus serialStatus,
            @RequestParam(required = false) UUID locationId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) UUID deliveredPartnerId,
            @RequestParam(required = false) OriginType originType,
            @ParameterObject Pageable pageable) {
        EquipmentFilter filter = new EquipmentFilter(
                serialNo, productId, status, serialStatus, locationId, projectId, deliveredPartnerId, originType);
        return ApiResponse.ok(
                PageResponse.from(equipmentService.list(filter, pageable).map(mapper::toResponse)));
    }

    /** 이력을 날짜순으로 넣는다. 없으면 404. */
    @GetMapping("/{id}")
    ApiResponse<EquipmentResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(mapper.toResponse(equipmentService.get(id)));
    }
}
