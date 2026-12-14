package kr.co.unipoint.asset.inventory.web;

import jakarta.validation.Valid;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.IdempotencyExecutor;
import kr.co.unipoint.asset.inventory.application.PeriodClosingService;
import kr.co.unipoint.asset.inventory.web.request.PeriodReopenRequest;
import kr.co.unipoint.asset.inventory.web.response.InventoryResponseMapper;
import kr.co.unipoint.asset.inventory.web.response.PeriodClosingListResponse;
import kr.co.unipoint.asset.inventory.web.response.PeriodClosingResponse;
import kr.co.unipoint.asset.user.api.LoginUser;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 월 마감 (API 목록 "월 마감 목록", "월 마감 하기", "월 마감 해제", 재고 원장 처리 규칙 9.3). 목록은 로그인한 누구나, 마감·해제는 {@code CLOSING}과 중복 요청
 * 키. {@code period}는 {@code 2026-11} 형식이고 아니면 400 {@code VALIDATION_FAILED}.
 */
@RestController
@RequestMapping("/api/v1/inventory/period-closing")
class PeriodClosingController {

    private final PeriodClosingService service;
    private final IdempotencyExecutor idempotency;
    private final InventoryResponseMapper mapper;

    PeriodClosingController(
            PeriodClosingService service, IdempotencyExecutor idempotency, InventoryResponseMapper mapper) {
        this.service = service;
        this.idempotency = idempotency;
        this.mapper = mapper;
    }

    /**
     * 기준일이 속한 달부터 이번 달까지 달마다 하나, 최근 달부터 한 페이지. 해결 안 된 정합성 점검 결과 수와 달마다 끝나지 않은 실사 수를 함께 준다.
     * 이력과 실사 번호는 달 상세에서 본다. 정렬은 받지 않는다.
     */
    @GetMapping
    ApiResponse<PeriodClosingListResponse> list(@ParameterObject Pageable pageable) {
        return ApiResponse.ok(mapper.toResponse(service.list(pageable)));
    }

    /** 한 달의 마감 상태·마감·해제 이력·끝나지 않은 실사. 기준일이 속한 달부터 이번 달까지가 아니면 404 {@code NOT_FOUND}. */
    @GetMapping("/{period}")
    ApiResponse<PeriodClosingResponse> get(@PathVariable String period) {
        return ApiResponse.ok(mapper.toResponse(service.get(parse(period))));
    }

    /**
     * 그달 말일까지의 재고를 스냅샷으로 남기고 그달 날짜의 처리·취소·금액 변경을 막는다(INV-46, #103). 마감 직전에 정합성 점검을 다시 돌린다. 오류: 마감할 수 없는
     * 달 400 {@code PERIOD_STATE_INVALID}({@code details.reason}: {@code CUTOVER_NOT_SET}·{@code BEFORE_CUTOVER}·{@code
     * NOT_ENDED}·{@code ALREADY_CLOSED}), 앞 달이 열림 400 {@code PERIOD_ORDER}, 끝나지 않은 실사 400 {@code PERIOD_STOCK_COUNT_OPEN}({@code
     * details.countNos}), 해결 안 된 점검 결과 400 {@code PERIOD_INTEGRITY_OPEN}({@code details.openCount}, INV-78).
     */
    @PostMapping("/{period}/close")
    @PreAuthorize("hasAuthority('CLOSING')")
    @SuppressWarnings("unchecked")
    ResponseEntity<ApiResponse<PeriodClosingResponse>> close(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @PathVariable String period) {
        YearMonth month = parse(period);
        return (ResponseEntity<ApiResponse<PeriodClosingResponse>>) idempotency.execute(
                key, user.id(), "inventory.period-closing.close", Map.of("period", period), () -> {
                    service.close(month, user.id());
                    return ResponseEntity.ok(ApiResponse.ok(mapper.toResponse(service.get(month))));
                });
    }

    /**
     * 마감을 푼다. 사유는 이력에 남고, 다시 마감하면 스냅샷을 새 버전으로 만든다(#17). 마감된 달의 잘못은 해제보다 이번 달 재고 조정을 먼저 쓴다(가이드 I3). 오류: 마감되지
     * 않은 달 400 {@code PERIOD_STATE_INVALID}({@code details.reason}: {@code NOT_CLOSED}), 뒤 달이 마감됨 400 {@code PERIOD_ORDER}.
     */
    @PostMapping("/{period}/reopen")
    @PreAuthorize("hasAuthority('CLOSING')")
    @SuppressWarnings("unchecked")
    ResponseEntity<ApiResponse<PeriodClosingResponse>> reopen(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @PathVariable String period,
            @Valid @RequestBody PeriodReopenRequest request) {
        YearMonth month = parse(period);
        return (ResponseEntity<ApiResponse<PeriodClosingResponse>>) idempotency.execute(
                key,
                user.id(),
                "inventory.period-closing.reopen",
                Map.of("period", period, "reason", request.reason()),
                () -> {
                    service.reopen(month, request.reason(), user.id());
                    return ResponseEntity.ok(ApiResponse.ok(mapper.toResponse(service.get(month))));
                });
    }

    private static YearMonth parse(String period) {
        if (period.matches("\\d{4}-\\d{2}")) {
            try {
                return YearMonth.parse(period);
            } catch (DateTimeParseException e) {
                // 아래에서 형식 오류로 알린다
            }
        }
        throw BusinessException.invalidField("period", "FORMAT", "기간은 2026-11 형식입니다");
    }
}
