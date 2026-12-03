package kr.co.unipoint.asset.partner.web.response;

import java.util.UUID;

/** 응답 객체 {@code Contact} (API 명세서 3절). */
public record ContactResponse(
        UUID id,
        String name,
        String department,
        String position,
        String phone,
        String email,
        boolean isPrimary,
        int version) {}
