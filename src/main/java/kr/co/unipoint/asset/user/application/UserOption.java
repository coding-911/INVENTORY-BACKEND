package kr.co.unipoint.asset.user.application;

import java.util.UUID;

/** 고르기 목록의 사람 한 명(승인자·재고 담당자). */
public record UserOption(UUID id, String name) {}
