package kr.co.unipoint.asset.allocation.web;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.allocation.application.AllocationFilter;
import kr.co.unipoint.asset.allocation.application.AllocationService;
import kr.co.unipoint.asset.allocation.application.AllocationService.AllocateCommand;
import kr.co.unipoint.asset.allocation.application.AllocationService.Moved;
import kr.co.unipoint.asset.allocation.domain.AllocationSource;
import kr.co.unipoint.asset.allocation.domain.AllocationStatus;
import kr.co.unipoint.asset.allocation.web.request.AllocationChangeRequest;
import kr.co.unipoint.asset.allocation.web.request.AllocationCreateRequest;
import kr.co.unipoint.asset.allocation.web.request.AllocationMoveRequest;
import kr.co.unipoint.asset.allocation.web.request.AllocationPlannedRequest;
import kr.co.unipoint.asset.allocation.web.request.AllocationReleaseRequest;
import kr.co.unipoint.asset.allocation.web.response.AllocationMoveResponse;
import kr.co.unipoint.asset.allocation.web.response.AllocationPageResponse;
import kr.co.unipoint.asset.allocation.web.response.AllocationResponse;
import kr.co.unipoint.asset.allocation.web.response.AllocationResponseMapper;
import kr.co.unipoint.asset.allocation.web.response.AvailableAllocationResponse;
import kr.co.unipoint.asset.allocation.web.response.AvailableAllocationResponse.AvailableEquipmentResponse;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.IdempotencyExecutor;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.user.api.LoginUser;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.SortDefault;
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
 * 보유 재고 배정 (API 목록 "배정 …", INV-24·35·37·38). 조회는 로그인한 누구나, 나머지는 {@code STOCK_OPERATE}이고 {@code Idempotency-Key}가 필수다.
 * 배정 가능 수량 = 그 제품·소유의 자사 창고 정상 재고 − 활성 보유 배정. 배정은 원장을 쓰지 않는다.
 */
@RestController
@RequestMapping("/api/v1/allocation")
class AllocationController {

    private final AllocationService service;
    private final AllocationResponseMapper mapper;
    private final IdempotencyExecutor idempotency;

    AllocationController(AllocationService service, AllocationResponseMapper mapper, IdempotencyExecutor idempotency) {
        this.service = service;
        this.mapper = mapper;
        this.idempotency = idempotency;
    }

    /**
     * @param status 상태, 여러 개 가능. 기본 활성만
     * @param pageable 정렬할 수 있는 항목: createdAt, itemCode, projectCode. 기본 createdAt 내림차순
     */
    @GetMapping
    ApiResponse<AllocationPageResponse> list(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) UUID loanDocumentId,
            @RequestParam(required = false) UUID productId,
            @RequestParam(required = false) AllocationSource sourceType,
            @RequestParam(required = false) List<AllocationStatus> status,
            @RequestParam(required = false) UUID equipmentId,
            @ParameterObject @SortDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        AllocationFilter filter =
                new AllocationFilter(projectId, loanDocumentId, productId, sourceType, status, equipmentId);
        return ApiResponse.ok(AllocationPageResponse.of(
                PageResponse.from(service.list(filter, pageable).map(mapper::toResponse)), service.summary(filter)));
    }

    /**
     * 그 제품의 자사 창고 정상 재고에서 배정할 수 있는 수량을 소유마다 준다. 시리얼 제품의 장비 후보는 {@code /available/equipment}.
     *
     * @param ownerType 이 소유만. 없으면 모든 소유
     * @param ownerPartnerId 타사 소유면 이 업체만
     */
    @GetMapping("/available")
    ApiResponse<AvailableAllocationResponse> available(
            @RequestParam UUID productId,
            @RequestParam(required = false) OwnerType ownerType,
            @RequestParam(required = false) UUID ownerPartnerId) {
        return ApiResponse.ok(mapper.toResponse(service.available(productId, ownerType, ownerPartnerId)));
    }

    /**
     * 배정할 수 있는 장비: 그 제품의 정상·자사 창고·활성 배정 없는 장비. 위치 코드·시리얼 순.
     *
     * @param ownerType 이 소유만. 없으면 모든 소유
     * @param ownerPartnerId 타사 소유면 이 업체만
     * @param serialNo 시리얼에 들어 있는 글자. 3자 이상(1~2자면 400)
     * @param pageable 정렬은 받지 않는다
     */
    @GetMapping("/available/equipment")
    ApiResponse<PageResponse<AvailableEquipmentResponse>> availableEquipment(
            @RequestParam UUID productId,
            @RequestParam(required = false) OwnerType ownerType,
            @RequestParam(required = false) UUID ownerPartnerId,
            @RequestParam(required = false) String serialNo,
            @ParameterObject Pageable pageable) {
        return ApiResponse.ok(
                PageResponse.from(service.availableEquipment(productId, ownerType, ownerPartnerId, serialNo, pageable)
                        .map(mapper::toResponse)));
    }

    /** 이력(오래된 것부터)을 넣는다. 없으면 404. */
    @GetMapping("/{id}")
    ApiResponse<AllocationResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(mapper.toResponse(service.get(id)));
    }

    /**
     * 보유 재고를 진행 중인 프로젝트(스탁 제외)에 배정한다. 수량 배정은 {@code quantity}·{@code ownerType}, 장비 배정은 {@code equipmentId}(정상·자사
     * 창고, 소유는 장비를 따른다). 배정 가능 수량을 넘으면 400 {@code ALLOCATION_EXCEEDS_AVAILABLE}({@code details.availableQuantity}), 다른 활성
     * 배정이 있는 장비는 400 {@code EQUIPMENT_ALREADY_ALLOCATED}, 정상·자사 창고가 아닌 장비는 400 {@code EQUIPMENT_STATE_INVALID}, 실사 범위면 400
     * {@code STOCK_COUNT_LOCKED}. 동시에 하면 한 사람만 성공한다. 201.
     */
    @PostMapping
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    @SuppressWarnings("unchecked")
    ResponseEntity<ApiResponse<AllocationResponse>> allocate(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody AllocationCreateRequest request) {
        AllocateCommand command = new AllocateCommand(
                request.projectId(),
                request.loanDocumentId(),
                request.productId(),
                request.ownerType(),
                request.ownerPartnerId(),
                request.quantity(),
                request.equipmentId(),
                request.note());
        return (ResponseEntity<ApiResponse<AllocationResponse>>) idempotency.execute(
                key, user.id(), "allocation.allocate", request, () -> {
                    UUID id = service.allocate(command, user.id());
                    return ResponseEntity.status(HttpStatus.CREATED)
                            .body(ApiResponse.created(mapper.toResponse(service.get(id))));
                });
    }

    /**
     * 확정 매입·선발주 문서의 창고 경유 품목에서 아직 들어오지 않은 수량을 진행 중인 프로젝트(스탁 제외)에 배정한다(#88). 품목의 예정 배정 합계가 발주 잔량을
     * 넘으면 400 {@code ALLOCATION_EXCEEDS_REMAINING}({@code details.plannableQuantity}). 창고 재고·배정 가능 수량은 바뀌지 않는다. 입고하면 받은
     * 수량만큼 보유·검수 대기 배정으로 바뀌고, 잔량을 마감하면 풀린다. 201.
     */
    @PostMapping("/planned")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    @SuppressWarnings("unchecked")
    ResponseEntity<ApiResponse<AllocationResponse>> allocatePlanned(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody AllocationPlannedRequest request) {
        return (ResponseEntity<ApiResponse<AllocationResponse>>) idempotency.execute(
                key, user.id(), "allocation.planned", request, () -> {
                    UUID id = service.allocatePlanned(
                            request.projectId(),
                            request.loanDocumentId(),
                            request.sourceTradeLineId(),
                            request.quantity(),
                            request.note(),
                            user.id());
                    return ResponseEntity.status(HttpStatus.CREATED)
                            .body(ApiResponse.created(mapper.toResponse(service.get(id))));
                });
    }

    /**
     * 활성 배정의 수량·비고를 바꾼다. 늘리면 배정 가능 수량 안에서(400 {@code ALLOCATION_EXCEEDS_AVAILABLE}), 줄이면 소진 수량 이상으로(400, INV-37).
     * 장비 배정의 수량은 바꿀 수 없다. 활성이 아니면 400 {@code ALLOCATION_STATE_INVALID}, version이 다르면 409.
     */
    @PatchMapping("/{id}")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    @SuppressWarnings("unchecked")
    ResponseEntity<ApiResponse<AllocationResponse>> change(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @PathVariable UUID id,
            @Valid @RequestBody AllocationChangeRequest request) {
        return (ResponseEntity<ApiResponse<AllocationResponse>>) idempotency.execute(
                key, user.id(), "allocation.change", new Keyed<>(id, request), () -> {
                    service.change(
                            id, request.version(), request.quantity(), request.note(), request.reason(), user.id());
                    return ResponseEntity.ok(ApiResponse.ok(mapper.toResponse(service.get(id))));
                });
    }

    /**
     * 활성 배정의 {@code quantity}(없으면 남은 전부)를 다른 프로젝트로 옮긴다. 원래 배정은 줄거나 해제되고 같은 출처·소유·장비로 새 배정이 생긴다. 배정 가능
     * 수량은 바뀌지 않는다. 201.
     */
    @PostMapping("/{id}/move")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    @SuppressWarnings("unchecked")
    ResponseEntity<ApiResponse<AllocationMoveResponse>> move(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @PathVariable UUID id,
            @Valid @RequestBody AllocationMoveRequest request) {
        return (ResponseEntity<ApiResponse<AllocationMoveResponse>>) idempotency.execute(
                key, user.id(), "allocation.move", new Keyed<>(id, request), () -> {
                    Moved moved = service.move(
                            id,
                            request.version(),
                            request.projectId(),
                            request.loanDocumentId(),
                            request.quantity(),
                            request.reason(),
                            user.id());
                    return ResponseEntity.status(HttpStatus.CREATED)
                            .body(ApiResponse.created(new AllocationMoveResponse(
                                    mapper.toResponse(service.get(moved.fromId())),
                                    mapper.toResponse(service.get(moved.toId())))));
                });
    }

    /** 활성 배정의 남은 수량을 풀어 해제한다. 소진된 수량은 남는다. 배정은 지우지 않는다. */
    @PostMapping("/{id}/release")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    @SuppressWarnings("unchecked")
    ResponseEntity<ApiResponse<AllocationResponse>> release(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @PathVariable UUID id,
            @Valid @RequestBody AllocationReleaseRequest request) {
        return (ResponseEntity<ApiResponse<AllocationResponse>>) idempotency.execute(
                key, user.id(), "allocation.release", new Keyed<>(id, request), () -> {
                    service.release(id, request.version(), request.reason(), user.id());
                    return ResponseEntity.ok(ApiResponse.ok(mapper.toResponse(service.get(id))));
                });
    }

    /** 같은 중복 요청 키로 다른 배정을 바꾸지 않게 배정 id까지 비교한다. */
    private record Keyed<T>(UUID id, T request) {}
}
