package kr.co.unipoint.asset.loan.application;

import java.util.UUID;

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

    /** @param serialNo 미확인 장비면 null */
    public record EquipmentRef(UUID id, String serialNo) {}

    /** 정산 기록의 처리 묶음. */
    public record LoanTransactionRef(UUID id, String transactionNo) {}

    /**
     * ② 전환 정산의 거래 문서.
     *
     * @param tradeType 차입이면 PURCHASE, 대여면 SALES
     */
    public record ConvertedDocumentRef(UUID id, String documentNo, String tradeType) {}
}
