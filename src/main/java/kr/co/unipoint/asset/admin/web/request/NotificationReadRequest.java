package kr.co.unipoint.asset.admin.web.request;

import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;

/**
 * 알림 읽음 표시 요청 (API 목록 "알림 읽음 표시"). {@code ids}나 {@code all: true} 중 하나를 보낸다.
 *
 * @param ids 읽음으로 바꿀 알림
 * @param all true면 내 읽지 않은 알림 모두
 */
public record NotificationReadRequest(List<@NotNull UUID> ids, Boolean all) {}
