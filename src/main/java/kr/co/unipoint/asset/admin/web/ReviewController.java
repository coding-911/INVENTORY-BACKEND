package kr.co.unipoint.asset.admin.web;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import kr.co.unipoint.asset.admin.api.ReviewKind;
import kr.co.unipoint.asset.admin.api.ReviewStatus;
import kr.co.unipoint.asset.admin.application.ReviewFilter;
import kr.co.unipoint.asset.admin.application.ReviewService;
import kr.co.unipoint.asset.admin.application.ReviewView;
import kr.co.unipoint.asset.admin.web.request.ReviewApproveRequest;
import kr.co.unipoint.asset.admin.web.request.ReviewConfirmRequest;
import kr.co.unipoint.asset.admin.web.request.ReviewRejectRequest;
import kr.co.unipoint.asset.admin.web.request.ReviewWithdrawRequest;
import kr.co.unipoint.asset.admin.web.response.AdminResponseMapper;
import kr.co.unipoint.asset.admin.web.response.ReviewRequestResponse;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.IdempotencyExecutor;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.user.api.LoginUser;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.SortDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 승인·확인 대기함 (API 목록 "승인·확인 대기함 목록", "승인·확인 요청 상세", "승인", "반려", "확인 (사후 확인)"). 목록·상세는 로그인한 누구나(자기가 올린
 * 요청만, {@code APPROVE}면 전부), 승인·반려·확인은 {@code APPROVE}(권한 매트릭스). 승인·반려는 중복 요청 키 필수.
 */
@RestController
@RequestMapping("/api/v1/admin/review")
class ReviewController {

    private static final String APPROVE = "APPROVE";

    private final ReviewService reviewService;
    private final IdempotencyExecutor idempotency;
    private final AdminResponseMapper mapper;

    ReviewController(ReviewService reviewService, IdempotencyExecutor idempotency, AdminResponseMapper mapper) {
        this.reviewService = reviewService;
        this.idempotency = idempotency;
        this.mapper = mapper;
    }

    /**
     * @param status 여러 개 가능. 보내지 않으면 대기(PENDING)만
     * @param kind {@code APPROVAL}(승인) 또는 {@code CONFIRM}(확인)
     * @param requestType 요청 종류. 예: {@code UNPLANNED_RECEIPT}, {@code SERIAL_CHANGE}
     * @param requestedBy 요청한 사람. {@code APPROVE}가 없으면 무시하고 자기 요청만 보인다
     * @param mine true면 내가 올린 요청만
     * @param assignedToMe true면 나를 승인자로 지정한 요청만
     * @param pageable 정렬할 수 있는 항목: requestedAt, decidedAt. 기본 requestedAt 내림차순
     */
    @GetMapping
    ApiResponse<PageResponse<ReviewRequestResponse>> list(
            @AuthenticationPrincipal LoginUser user,
            @RequestParam(required = false) List<ReviewStatus> status,
            @RequestParam(required = false) ReviewKind kind,
            @RequestParam(required = false) String requestType,
            @RequestParam(required = false) UUID requestedBy,
            @RequestParam(required = false) Boolean mine,
            @RequestParam(required = false) Boolean assignedToMe,
            @ParameterObject @SortDefault(sort = "requestedAt", direction = Sort.Direction.DESC) Pageable pageable) {
        ReviewFilter filter = new ReviewFilter(
                status == null || status.isEmpty() ? List.of(ReviewStatus.PENDING) : status,
                kind,
                requestType == null || requestType.isBlank() ? null : requestType,
                Boolean.TRUE.equals(mine) ? user.id() : requestedBy,
                Boolean.TRUE.equals(assignedToMe) ? user.id() : null);
        return ApiResponse.ok(PageResponse.from(reviewService
                .list(filter, canApprove(user), user.id(), pageable)
                .map(mapper::toResponse)));
    }

    /** 대상 내용은 담지 않는다. 화면이 {@code target}으로 대상 상세(처리 묶음·장비 이력 등)를 따로 부른다. 없거나 볼 수 없는 요청이면 404. */
    @GetMapping("/{id}")
    ApiResponse<ReviewRequestResponse> get(@AuthenticationPrincipal LoginUser user, @PathVariable UUID id) {
        return ApiResponse.ok(mapper.toResponse(reviewService.get(id, canApprove(user), user.id())));
    }

    /**
     * 승인 종류만(아니면 400 {@code REVIEW_KIND_MISMATCH}). 이미 처리된 요청은 400 {@code REVIEW_ALREADY_DECIDED}(INV-77), version이 다르면
     * 409. 대상 모듈이 같은 트랜잭션에서 반영한다.
     */
    @PostMapping("/{id}/approve")
    @PreAuthorize("hasAuthority('APPROVE')")
    ResponseEntity<ApiResponse<ReviewRequestResponse>> approve(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @PathVariable UUID id,
            @Valid @RequestBody ReviewApproveRequest request) {
        return decided(
                key,
                user,
                "admin.review.approve",
                new DecisionKey(id, request),
                () -> reviewService.approve(id, request.version(), request.reason(), user.id()));
    }

    /** 승인 종류만. 사유 필수. 요청한 사람에게 반려 알림({@code REVIEW_REJECTED})을 만들고 대상 모듈이 되돌린다. 오류는 승인과 같다. */
    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAuthority('APPROVE')")
    ResponseEntity<ApiResponse<ReviewRequestResponse>> reject(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @PathVariable UUID id,
            @Valid @RequestBody ReviewRejectRequest request) {
        return decided(
                key,
                user,
                "admin.review.reject",
                new DecisionKey(id, request),
                () -> reviewService.reject(id, request.version(), request.reason(), user.id()));
    }

    /**
     * 요청한 사람이 대기 중인 승인 요청을 거둔다(거둠 {@code WITHDRAWN}, INV-62). 승인 종류만. 대상 모듈이 요청 전으로 되돌린다. 요청한 사람이 아니면 403(볼 수
     * 없는 요청이면 404). 나머지 오류는 승인과 같다.
     */
    @PostMapping("/{id}/withdraw")
    ResponseEntity<ApiResponse<ReviewRequestResponse>> withdraw(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @PathVariable UUID id,
            @Valid @RequestBody ReviewWithdrawRequest request) {
        return decided(
                key,
                user,
                "admin.review.withdraw",
                new DecisionKey(id, request),
                () -> reviewService.withdraw(id, request.version(), request.reason(), canApprove(user), user.id()));
    }

    /** 확인 종류만(아니면 400 {@code REVIEW_KIND_MISMATCH}). 봤다는 표시만 하고 재고는 바꾸지 않는다. 틀렸으면 처리 취소·정정을 따로 한다. */
    @PostMapping("/{id}/confirm")
    @PreAuthorize("hasAuthority('APPROVE')")
    ApiResponse<ReviewRequestResponse> confirm(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody ReviewConfirmRequest request) {
        return ApiResponse.ok(
                mapper.toResponse(reviewService.confirm(id, request.version(), request.note(), user.id())));
    }

    /** 중복 요청 키로 감싸 처리한다. 같은 키로 다시 오면 처음 응답을 그대로 돌려준다. */
    @SuppressWarnings("unchecked")
    private ResponseEntity<ApiResponse<ReviewRequestResponse>> decided(
            UUID key, LoginUser user, String action, Object request, Supplier<ReviewView> work) {
        return (ResponseEntity<ApiResponse<ReviewRequestResponse>>) idempotency.execute(
                key,
                user.id(),
                action,
                request,
                () -> ResponseEntity.ok(ApiResponse.ok(mapper.toResponse(work.get()))));
    }

    /** 같은 중복 요청 키로 다른 요청을 처리하지 않게 요청 id까지 비교한다. */
    private record DecisionKey(UUID id, Object request) {}

    private static boolean canApprove(LoginUser user) {
        return user.permissions().contains(APPROVE);
    }
}
