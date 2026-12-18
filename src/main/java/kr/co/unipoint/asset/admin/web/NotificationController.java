package kr.co.unipoint.asset.admin.web;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.admin.application.NotificationService;
import kr.co.unipoint.asset.admin.application.NotificationService.NotificationPage;
import kr.co.unipoint.asset.admin.web.request.NotificationReadRequest;
import kr.co.unipoint.asset.admin.web.response.AdminResponseMapper;
import kr.co.unipoint.asset.admin.web.response.NotificationListResponse;
import kr.co.unipoint.asset.admin.web.response.NotificationReadResponse;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.user.api.LoginUser;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 내 알림 (API 목록 "내 알림 목록", "알림 읽음 표시"). 로그인한 누구나, 자기 알림만. 화면 알림만 둔다(#98). */
@RestController
@RequestMapping("/api/v1/admin/notification")
class NotificationController {

    private final NotificationService notificationService;
    private final AdminResponseMapper mapper;

    NotificationController(NotificationService notificationService, AdminResponseMapper mapper) {
        this.notificationService = notificationService;
        this.mapper = mapper;
    }

    /**
     * 최근 것부터. {@code unreadCount}는 {@code unreadOnly}와 상관없이 내 읽지 않은 알림 수다({@code excludeTypes}는 뺀다).
     *
     * @param unreadOnly true면 읽지 않은 알림만
     * @param excludeTypes 뺄 알림 종류. 여러 개 가능. 목록과 {@code unreadCount} 모두에서 뺀다(예: 대기함 수로 따로 보이는 {@code REVIEW_REQUESTED})
     * @param pageable 정렬은 받지 않는다(만든 시각 내림차순 고정)
     */
    @GetMapping
    ApiResponse<NotificationListResponse> list(
            @AuthenticationPrincipal LoginUser user,
            @RequestParam(required = false) Boolean unreadOnly,
            @RequestParam(required = false) List<String> excludeTypes,
            @ParameterObject Pageable pageable) {
        NotificationPage result = notificationService.list(
                user.id(), Boolean.TRUE.equals(unreadOnly), excludeTypes == null ? List.of() : excludeTypes, pageable);
        return ApiResponse.ok(new NotificationListResponse(
                result.page().getContent().stream().map(mapper::toResponse).toList(),
                result.page().getNumber() + 1,
                result.page().getSize(),
                result.page().getTotalElements(),
                result.unreadCount()));
    }

    /** {@code ids}나 {@code all: true} 중 하나. 둘 다 없으면 400. 내 알림 중 읽지 않은 것만 읽은 시각을 채운다. */
    @PostMapping("/read")
    ApiResponse<NotificationReadResponse> read(
            @AuthenticationPrincipal LoginUser user, @Valid @RequestBody NotificationReadRequest request) {
        boolean all = Boolean.TRUE.equals(request.all());
        List<UUID> ids = request.ids() == null ? List.of() : request.ids();
        if (!all && ids.isEmpty()) {
            throw BusinessException.invalidField("ids", "REQUIRED", "읽음으로 바꿀 알림을 고르거나 all을 보내 주세요");
        }
        return ApiResponse.ok(new NotificationReadResponse(notificationService.markRead(user.id(), ids, all)));
    }
}
