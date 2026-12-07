package kr.co.unipoint.asset.user.application;

import java.util.UUID;

/** 승인자로 고를 수 있는 사람. */
public record ApproverView(UUID id, String name) {}
