package kr.co.unipoint.asset.user.web.request;

import jakarta.validation.constraints.NotBlank;

/**
 * 회원 탈퇴 요청 (API 목록 "회원 탈퇴").
 *
 * @param password 본인 확인용 지금 비밀번호
 */
public record WithdrawRequest(@NotBlank @PasswordMaxBytes String password) {}
