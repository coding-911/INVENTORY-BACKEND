package kr.co.unipoint.asset.admin.application;

import java.util.List;
import java.util.UUID;
import java.util.function.BiFunction;
import kr.co.unipoint.asset.admin.api.ReviewDecided;
import kr.co.unipoint.asset.admin.api.ReviewStatus;
import kr.co.unipoint.asset.admin.domain.Notification;
import kr.co.unipoint.asset.admin.domain.NotificationRepository;
import kr.co.unipoint.asset.admin.domain.ReviewRequest;
import kr.co.unipoint.asset.admin.domain.ReviewRequestRepository;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 승인·확인 대기함 (API 목록 "승인·확인 대기함 목록", "승인·확인 요청 상세", "승인", "반려", "확인 (사후 확인)", 확정 사항 #84, INV-77). {@code APPROVE}가
 * 없으면 자기가 올린 요청만 본다. 승인·반려·거둠은 {@link ReviewDecided}로 대상 모듈에 알려 같은 트랜잭션에서 처리하게 한다.
 */
@Service
public class ReviewService {

    private final ReviewRequestRepository requests;
    private final NotificationRepository notifications;
    private final ReviewQueries queries;
    private final ApplicationEventPublisher events;

    ReviewService(
            ReviewRequestRepository requests,
            NotificationRepository notifications,
            ReviewQueries queries,
            ApplicationEventPublisher events) {
        this.requests = requests;
        this.notifications = notifications;
        this.queries = queries;
        this.events = events;
    }

    /** @param canApprove {@code APPROVE}가 없으면 요청한 사람 조건을 로그인한 사람으로 바꾼다 */
    @Transactional(readOnly = true)
    public Page<ReviewView> list(ReviewFilter filter, boolean canApprove, UUID userId, Pageable pageable) {
        ReviewFilter visible = canApprove
                ? filter
                : new ReviewFilter(filter.statuses(), filter.kind(), filter.requestType(), userId, filter.reviewer());
        return queries.findPage(visible, pageable);
    }

    /** 없거나, {@code APPROVE} 없이 남이 올린 요청이면 404. */
    @Transactional(readOnly = true)
    public ReviewView get(UUID id, boolean canApprove, UUID userId) {
        ReviewView view = queries.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (!canApprove && !view.requestedBy().id().equals(userId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        return view;
    }

    /**
     * 승인 종류만. 요청한 사람(과 함께 받을 사람이 있으면 그 사람)에게 승인 알림을 만들고(직접 승인한 사람은 빼고) 대상 모듈이 반영한다. 검사 순서: 없음 404 → 종류 → 이미 처리됨 →
     * version. 대상 모듈이 처리하다 실패하면 승인·알림도 저장되지 않는다.
     */
    @Transactional
    public ReviewView approve(UUID id, int version, String reason, UUID actorId) {
        ReviewRequest request = lock(id);
        request.approve(version, reason, actorId);
        finish(request);
        notifyDecision(request, Notification::reviewApproved, actorId);
        events.publishEvent(decided(request, ReviewStatus.APPROVED, actorId));
        return reread(id);
    }

    /**
     * 승인 종류만. 요청한 사람(과 함께 받을 사람이 있으면 그 사람)에게 반려 알림을 만들고(직접 반려한 사람은 빼고) 대상 모듈이 되돌린다. 검사 순서는 승인과 같다.
     */
    @Transactional
    public ReviewView reject(UUID id, int version, String reason, UUID actorId) {
        ReviewRequest request = lock(id);
        request.reject(version, reason, actorId);
        finish(request);
        notifyDecision(request, Notification::reviewRejected, actorId);
        events.publishEvent(decided(request, ReviewStatus.REJECTED, actorId));
        return reread(id);
    }

    /**
     * 요청한 사람이 대기 중인 승인 요청을 거둔다(승인 종류만, INV-62). 대상 모듈이 요청 전으로 되돌린다(폐기는 묶은 장비를 푼다). 알림은 만들지 않고 승인자의 요청 알림만
     * 읽음으로 바꾼다. 검사 순서: 없음·볼 수 없음 404 → 요청한 사람이 아님 403 → 종류 → 이미 처리됨 → version.
     *
     * @param canApprove {@code APPROVE}가 없으면 남이 올린 요청은 없는 것으로 본다
     */
    @Transactional
    public ReviewView withdraw(UUID id, int version, String reason, boolean canApprove, UUID actorId) {
        ReviewRequest request = lock(id);
        if (!request.requestedBy().equals(actorId)) {
            throw new BusinessException(
                    canApprove ? ErrorCode.FORBIDDEN : ErrorCode.NOT_FOUND,
                    canApprove ? "요청한 사람만 거둘 수 있습니다" : null,
                    canApprove ? "INV-62" : null,
                    null);
        }
        request.withdraw(version, reason, actorId);
        finish(request);
        events.publishEvent(decided(request, ReviewStatus.WITHDRAWN, actorId));
        return reread(id);
    }

    /** 확인 종류만. 이미 반영된 처리를 봤다는 표시만 하고 재고는 바꾸지 않는다. 요청자에게 알리지 않는다. 검사 순서는 승인과 같다. */
    @Transactional
    public ReviewView confirm(UUID id, int version, String note, UUID actorId) {
        ReviewRequest request = lock(id);
        request.confirm(version, note, actorId);
        finish(request);
        return reread(id);
    }

    /** 처리를 저장하고, 이 요청의 요청 알림은 승인자가 다시 보지 않게 읽음으로 바꾼다. */
    private void finish(ReviewRequest request) {
        requests.saveAndFlush(request);
        notifications.markReviewRequestedRead(List.of(request.id()));
    }

    /** 요청한 사람과, 따로 있으면 함께 받을 사람에게 알린다. 직접 승인·반려한 사람은 이미 알므로 빼고, 같은 사람에게 두 번 보내지 않는다. */
    private void notifyDecision(
            ReviewRequest request, BiFunction<ReviewRequest, UUID, Notification> notification, UUID actorId) {
        UUID requester = request.requestedBy();
        if (!requester.equals(actorId)) {
            notifications.save(notification.apply(request, requester));
        }
        UUID also = request.alsoNotifyUserId();
        if (also != null && !also.equals(requester) && !also.equals(actorId)) {
            notifications.save(notification.apply(request, also));
        }
    }

    private ReviewRequest lock(UUID id) {
        return requests.lockById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private ReviewView reread(UUID id) {
        return queries.findById(id).orElseThrow();
    }

    private static ReviewDecided decided(ReviewRequest request, ReviewStatus status, UUID actorId) {
        return new ReviewDecided(
                request.id(),
                request.requestType(),
                request.targetType(),
                request.targetId(),
                status,
                request.decisionReason(),
                actorId);
    }
}
