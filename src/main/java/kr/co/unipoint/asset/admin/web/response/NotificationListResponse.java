package kr.co.unipoint.asset.admin.web.response;

import java.util.List;

/**
 * 내 알림 목록 응답의 {@code data}: 페이지 목록(API 명세서 1.7)에 읽지 않은 알림 수를 더한다.
 *
 * @param unreadCount 목록 조건과 상관없이 내 읽지 않은 알림 수. 화면 상단 표시에 쓴다
 */
public record NotificationListResponse(
        List<NotificationResponse> items, int page, int size, long totalCount, long unreadCount) {

    public NotificationListResponse {
        items = List.copyOf(items);
    }
}
