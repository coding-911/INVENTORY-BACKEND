package kr.co.unipoint.asset.common.api;

/**
 * 이메일 형식 {@code 아이디@도메인.끝}: {@code @}가 하나, 그 뒤에 {@code .}가 있고 그 사이와 양끝이 비어 있지 않아야 한다. 빈 문자열은 값
 * 없음이라 통과한다(API 명세서 1.9). 요청의 {@code @Pattern(regexp = EmailFormat.REGEX, message = EmailFormat.MESSAGE)}로 쓴다.
 */
public final class EmailFormat {

    public static final String REGEX = "\\s*|[^@\\s]+@[^@\\s.]+(\\.[^@\\s.]+)+";
    public static final String MESSAGE = "이메일 형식(아이디@도메인.끝)이 아닙니다";

    private EmailFormat() {}
}
