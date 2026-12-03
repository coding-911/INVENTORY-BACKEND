package kr.co.unipoint.asset.partner.domain;

import java.util.Set;

/**
 * 거래처 등록·수정에서 받는 항목 (API 목록 "거래처 등록", "거래처 수정"). 수정에서는 null이 "바꾸지 않음"이다.
 *
 * @param roles 보내면 통째로 바뀐다
 * @param active 등록에서는 보지 않는다(항상 사용 중)
 */
public record PartnerFields(
        String partnerName,
        String businessRegNo,
        String address,
        String phone,
        Set<PartnerRole> roles,
        Boolean active,
        String note) {}
