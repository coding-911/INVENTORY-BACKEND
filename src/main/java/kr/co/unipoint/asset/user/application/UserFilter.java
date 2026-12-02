package kr.co.unipoint.asset.user.application;

import java.util.List;

/**
 * 사용자 목록 검색 조건. 모두 주지 않으면 조건 없음.
 *
 * @param keyword 로그인 ID·이름에 들어 있는 글자(대소문자 무시). 비었으면 null
 * @param roleCodes 역할 코드 중 하나. 비었으면 모든 역할
 * @param active 사용 여부. null이면 둘 다
 */
public record UserFilter(String keyword, List<String> roleCodes, Boolean active) {

    public UserFilter {
        keyword = keyword == null || keyword.isBlank() ? null : keyword.strip();
        roleCodes = roleCodes == null ? List.of() : List.copyOf(roleCodes);
    }
}
