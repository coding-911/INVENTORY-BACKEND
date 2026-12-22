package kr.co.unipoint.asset.project.application;

import java.util.UUID;
import kr.co.unipoint.asset.project.domain.TradeDocumentStatus;
import kr.co.unipoint.asset.project.domain.TradeType;

/**
 * 응답 객체가 다른 기록을 가리키는 모양 (API 명세서 3절). 응답에서도 그대로 쓴다. OpenAPI 스키마 이름이 클래스 이름이라 다른 모듈의 같은 이름 참조와 필드를
 * 똑같이 둔다.
 */
public final class Refs {

    private Refs() {}

    public record ProjectRef(UUID id, String projectCode, String projectName) {}

    public record PartnerRef(UUID id, String partnerName) {}

    /**
     * Item Code·제품명은 지금 값이다.
     *
     * @param unit 제품 단위(예: EA)
     */
    public record ProductRef(UUID id, String itemCode, String productName, String unit) {}

    public record UserRef(UUID id, String name) {}

    /** 차입 상환 배정의 대상 차입 문서. */
    public record LoanDocumentRef(UUID id, String loanNo) {}

    /**
     * 처리가 자동으로 푼 배정(#88). 프로젝트 배정이면 {@code project}, 차입 상환 배정이면 {@code loanDocument}.
     *
     * @param quantity 풀린 수량
     */
    public record ReleasedAllocationRef(
            UUID id, ProjectRef project, LoanDocumentRef loanDocument, ProductRef product, int quantity) {}

    public record TradeDocumentRef(UUID id, String documentNo, TradeType tradeType, TradeDocumentStatus status) {}
}
