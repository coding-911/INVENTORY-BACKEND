package kr.co.unipoint.asset.partner.application;

import java.util.UUID;

/** 담당자 한 명 (응답 객체 {@code Contact}, API 명세서 3절). */
public record ContactView(
        UUID id,
        String name,
        String department,
        String position,
        String phone,
        String email,
        boolean primary,
        int version) {}
