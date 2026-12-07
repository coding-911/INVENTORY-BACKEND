package kr.co.unipoint.asset.user.web.response;

import java.util.UUID;

/** 승인자 목록 한 줄. */
public record ApproverResponse(UUID id, String name) {}
