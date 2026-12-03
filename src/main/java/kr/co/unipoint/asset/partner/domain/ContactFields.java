package kr.co.unipoint.asset.partner.domain;

/** 담당자 추가·수정에서 받는 항목 (API 목록 "담당자 추가", "담당자 수정"). 수정에서는 null이 "바꾸지 않음"이다. */
public record ContactFields(
        String name, String department, String position, String phone, String email, Boolean primary) {}
