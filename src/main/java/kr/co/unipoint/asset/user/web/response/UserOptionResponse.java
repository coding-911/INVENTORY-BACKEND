package kr.co.unipoint.asset.user.web.response;

import java.util.UUID;

/** 사람 고르기 목록 한 줄(승인자·재고 담당자). */
public record UserOptionResponse(UUID id, String name) {}
