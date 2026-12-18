package kr.co.unipoint.asset.admin.application;

import java.util.Collection;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 내 알림 조회. 구현은 {@code infrastructure/persistence}. */
public interface NotificationQueries {

    /** 받는 사람의 알림을 최근 것부터. @param excludeTypes 이 종류는 뺀다. 비었으면 모두 */
    Page<NotificationView> findPage(
            UUID recipientUserId, boolean unreadOnly, Collection<String> excludeTypes, Pageable pageable);

    /** @param excludeTypes 이 종류는 세지 않는다. 비었으면 모두 */
    long countUnread(UUID recipientUserId, Collection<String> excludeTypes);
}
