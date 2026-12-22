package kr.co.unipoint.asset.equipment.web;

import jakarta.validation.Valid;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.CsvExport;
import kr.co.unipoint.asset.common.api.IdempotencyExecutor;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.equipment.application.EquipmentFilter;
import kr.co.unipoint.asset.equipment.application.EquipmentService;
import kr.co.unipoint.asset.equipment.application.EquipmentUpdate;
import kr.co.unipoint.asset.equipment.application.FieldRepairService;
import kr.co.unipoint.asset.equipment.application.PreCutoverItem;
import kr.co.unipoint.asset.equipment.domain.EquipmentStatus;
import kr.co.unipoint.asset.equipment.domain.OriginType;
import kr.co.unipoint.asset.equipment.domain.SerialStatus;
import kr.co.unipoint.asset.equipment.web.request.EquipmentUpdateRequest;
import kr.co.unipoint.asset.equipment.web.request.FieldRepairRequest;
import kr.co.unipoint.asset.equipment.web.request.PreCutoverDeliveryRequest;
import kr.co.unipoint.asset.equipment.web.response.EquipmentEventResponse;
import kr.co.unipoint.asset.equipment.web.response.EquipmentResponse;
import kr.co.unipoint.asset.equipment.web.response.EquipmentResponseMapper;
import kr.co.unipoint.asset.user.api.LoginUser;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 장비 목록·상세, 시리얼·메모 수정, 기준일 이전 납품 장비 등록, 현장 수리 기록 (API 목록 "장비 목록 (시리얼 찾기)", "장비 상세 (이력 포함)", "장비
 * 시리얼·메모 수정", "기준일 이전 납품 장비 등록", "현장 수리 기록"). 조회는 로그인한 누구나, 수정·현장 수리는 {@code STOCK_OPERATE}, 등록은 {@code
 * STOCK_ADJUST}와 {@code Idempotency-Key}.
 */
@RestController
@RequestMapping("/api/v1/equipment")
class EquipmentController {

    private static final String RECORD_CORRECT = "RECORD_CORRECT";

    private final EquipmentService equipmentService;
    private final FieldRepairService fieldRepairs;
    private final EquipmentResponseMapper mapper;
    private final IdempotencyExecutor idempotency;
    private final Clock clock;

    EquipmentController(
            EquipmentService equipmentService,
            FieldRepairService fieldRepairs,
            EquipmentResponseMapper mapper,
            IdempotencyExecutor idempotency,
            Clock clock) {
        this.clock = clock;
        this.equipmentService = equipmentService;
        this.fieldRepairs = fieldRepairs;
        this.mapper = mapper;
        this.idempotency = idempotency;
    }

    /**
     * 이력({@code events}) 없이 준다.
     *
     * @param serialNo 시리얼에 들어 있는 글자. 3자 이상(1~2자면 400)
     * @param status 여러 개 가능
     * @param locationId 현재 위치
     * @param loanLineId 이 대차 품목으로 받거나 내보낸 장비. 여러 개 가능(대차 정산·이동의 장비 고르기)
     * @param exchangeDocumentId 교환 요청으로 이 매입 문서에 반품했고 아직 대체 장비가 없는 장비(발주 입고의 대신 받는 장비 고르기)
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
            @RequestParam(required = false) List<UUID> loanLineId,
            @RequestParam(required = false) UUID exchangeDocumentId,
            @ParameterObject Pageable pageable) {
        EquipmentFilter filter = new EquipmentFilter(
                serialNo,
                productId,
                status,
                serialStatus,
                locationId,
                projectId,
                deliveredPartnerId,
                originType,
                loanLineId,
                exchangeDocumentId);
        return ApiResponse.ok(
                PageResponse.from(equipmentService.list(filter, pageable).map(mapper::toResponse)));
    }

    /**
     * 장비 목록 내보내기(CSV, TB11). 조건·정렬은 장비 목록과 같고 열은 화면과 같다(시리얼·상태·Item Code·제품명·단위·현재 위치·소유·납품처·프로젝트·마지막
     * 처리일). 50,000줄이 넘으면 400 {@code EXPORT_TOO_LARGE}.
     */
    @GetMapping("/export")
    ResponseEntity<byte[]> export(
            @RequestParam(required = false) String serialNo,
            @RequestParam(required = false) UUID productId,
            @RequestParam(required = false) List<EquipmentStatus> status,
            @RequestParam(required = false) SerialStatus serialStatus,
            @RequestParam(required = false) UUID locationId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) UUID deliveredPartnerId,
            @RequestParam(required = false) OriginType originType,
            @RequestParam(required = false) List<UUID> loanLineId,
            @RequestParam(required = false) UUID exchangeDocumentId,
            @ParameterObject Sort sort) {
        EquipmentFilter filter = new EquipmentFilter(
                serialNo,
                productId,
                status,
                serialStatus,
                locationId,
                projectId,
                deliveredPartnerId,
                originType,
                loanLineId,
                exchangeDocumentId);
        List<List<Object>> rows = CsvExport.fetchAll(p -> equipmentService.list(filter, p), sort).stream()
                .map(EquipmentCsv::row)
                .toList();
        return CsvExport.response("장비", LocalDate.now(clock), EquipmentCsv.HEADER, rows);
    }

    /** 이력을 날짜순으로 넣는다. 없으면 404. */
    @GetMapping("/{id}")
    ApiResponse<EquipmentResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(mapper.toResponse(equipmentService.get(id)));
    }

    /**
     * 보낸 것(시리얼·메모)만 바꾸고 이력과 함께 돌려준다. 확인된 시리얼을 바꾸면 사유와 승인자가 필요하고 사후 확인 요청({@code SERIAL_CHANGE})이 생긴다. 고객에게
     * 납품한 적이 있는 장비의 시리얼은 {@code RECORD_CORRECT}도 있어야 한다(없으면 403, 미확인 채우기는 제외). 겹치는 시리얼은 400 {@code
     * SERIAL_DUPLICATE}. 없으면 404, version이 다르면 409.
     */
    @PatchMapping("/{id}")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    ApiResponse<EquipmentResponse> update(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody EquipmentUpdateRequest request) {
        EquipmentUpdate update = new EquipmentUpdate(
                request.serialNo(), request.note(), request.reason(), request.reviewerId(), request.version());
        boolean canCorrectRecords = user.permissions().contains(RECORD_CORRECT);
        return ApiResponse.ok(mapper.toResponse(equipmentService.update(id, update, canCorrectRecords, user.id())));
    }

    /** 원장 없이 납품 완료 상태로 만든다. 납품일은 기준일보다 앞서야 한다. 만든 장비를 요청 순서대로 201로 돌려준다. */
    @PostMapping("/pre-cutover-delivery")
    @PreAuthorize("hasAuthority('STOCK_ADJUST')")
    @SuppressWarnings("unchecked")
    ResponseEntity<ApiResponse<List<EquipmentResponse>>> registerPreCutover(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody PreCutoverDeliveryRequest request) {
        List<PreCutoverItem> items = request.items().stream()
                .map(item -> new PreCutoverItem(
                        item.productId(),
                        item.serialNo(),
                        item.deliveredPartnerId(),
                        item.projectId(),
                        item.deliveredDate(),
                        item.salesDocumentId(),
                        item.note()))
                .toList();
        return (ResponseEntity<ApiResponse<List<EquipmentResponse>>>) idempotency.execute(
                key,
                user.id(),
                "equipment.pre-cutover-delivery",
                request,
                () -> ResponseEntity.status(HttpStatus.CREATED)
                        .body(ApiResponse.created(
                                equipmentService.getAll(equipmentService.registerPreCutover(items, user.id())).stream()
                                        .map(mapper::toResponse)
                                        .toList())));
    }

    /**
     * 고객 현장에서 고치고 끝난 수리를 장비 이력({@code FIELD_REPAIR})에만 남긴다. 재고·상태·위치·마지막 처리일은 그대로다. 납품 완료·임시 설치 장비만(아니면 400
     * {@code EQUIPMENT_STATE_INVALID}), 날짜는 업무 날짜 규칙을 따르고 장비의 마지막 처리일 이후({@code EQUIPMENT_DATE_ORDER}). 중복 요청 키는 받지
     * 않는다(다시 보내도 재고가 바뀌지 않는다). 없으면 404. 201, 남긴 이력.
     */
    @PostMapping("/{id}/field-repair")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    ResponseEntity<ApiResponse<EquipmentEventResponse>> fieldRepair(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody FieldRepairRequest request) {
        boolean canCorrectRecords = user.permissions().contains(RECORD_CORRECT);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.created(mapper.toResponse(fieldRepairs.record(
                        id, request.businessDate(), request.note(), canCorrectRecords, user.id()))));
    }
}
