package kr.co.unipoint.asset.admin.application;

import java.util.UUID;

/**
 * 응답 객체가 다른 기록을 가리키는 모양 (API 명세서 3절). 응답에서도 그대로 쓴다. OpenAPI 스키마 이름이 클래스 이름이라, 다른 모듈의 같은 이름 참조({@code
 * UserRef})와 필드를 똑같이 둔다.
 */
public final class AdminRefs {

    private AdminRefs() {}

    public record UserRef(UUID id, String name) {}

    /** @param type {@code STOCK_TRANSACTION}·{@code EQUIPMENT}·{@code REVIEW_REQUEST} 등 */
    public record TargetRef(String type, UUID id) {}
}
