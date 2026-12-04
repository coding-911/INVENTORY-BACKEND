package kr.co.unipoint.asset.admin.application;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 내 알림 조회. 구현은 {@code infrastructure/persistence}. */
public interface NotificationQueries {

    /** 받는 사람의 알림을 최근 것부터. */
    Page<NotificationView> findPage(UUID recipientUserId, boolean unreadOnly, Pageable pageable);

    long countUnread(UUID recipientUserId);
}
