package kr.co.unipoint.asset.admin.web.response;

/** 알림 읽음 표시 응답. @param updatedCount 이번에 읽음으로 바뀐 수(이미 읽은 것·남의 것은 세지 않는다) */
public record NotificationReadResponse(int updatedCount) {}
