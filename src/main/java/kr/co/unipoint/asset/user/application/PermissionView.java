package kr.co.unipoint.asset.user.application;

/** 권한 한 건 (응답 객체 {@code Permission}, API 명세서 3절). */
public record PermissionView(String code, String name, String description) {}
