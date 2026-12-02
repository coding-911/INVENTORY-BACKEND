package kr.co.unipoint.asset.user.web.request;

import jakarta.validation.constraints.NotBlank;

/**
 * 비밀번호 초기화 요청 (API 목록 "비밀번호 초기화"). 비밀번호 규칙은 없고 빈 값만 막는다 (#100). 길이는 해시 한도({@link PasswordMaxBytes})만 본다.
 *
 * @param newPassword 관리자가 정해 본인에게 전달할 비밀번호
 */
public record PasswordResetRequest(
        @NotBlank @PasswordMaxBytes String newPassword) {}
