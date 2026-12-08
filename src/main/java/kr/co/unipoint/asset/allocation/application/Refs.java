package kr.co.unipoint.asset.allocation.application;

import java.util.UUID;
import kr.co.unipoint.asset.allocation.domain.AllocationTarget;

/**
 * 응답 객체가 다른 기록을 가리키는 모양 (API 명세서 3절). 응답에서도 그대로 쓴다. OpenAPI 스키마 이름이 클래스 이름이라 다른 모듈의 같은 이름 참조와 필드를
 * 똑같이 둔다.
 */
public final class Refs {

    private Refs() {}

    public record ProjectRef(UUID id, String projectCode, String projectName) {}

    public record PartnerRef(UUID id, String partnerName) {}

    /** Item Code·제품명은 지금 값이다. */
    public record ProductRef(UUID id, String itemCode, String productName) {}

    public record UserRef(UUID id, String name) {}

    /** @param serialNo 미확인 장비면 null */
    public record EquipmentRef(UUID id, String serialNo) {}

    public record LocationRef(UUID id, String locationCode, String locationName, String locationType) {}

    /** 배정 대상. 차입 상환({@code LOAN_REPAY})은 대차 묶음에서 {@code loanDocument}를 더한다. */
    public record AllocationTargetRef(AllocationTarget type, ProjectRef project) {}

    /** 다른 배정. 옮김 이력의 상대 배정에 쓴다. */
    public record AllocationRef(UUID id, AllocationTargetRef target) {}
}
