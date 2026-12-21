package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.domain.TransactionType;

/**
 * 응답 객체가 다른 기록을 가리키는 모양 (API 명세서 3절). 응답에서도 그대로 쓴다. OpenAPI 스키마 이름이 클래스 이름이라, 다른 모듈의 같은 이름 참조({@code
 * PartnerRef}, {@code WarehouseRef} 등)와 필드를 똑같이 둔다.
 */
public final class Refs {

    private Refs() {}

    /** 제품. Item Code·제품명은 지금 값이다(원장 줄의 사본은 따로 있다). */
    public record ProductRef(UUID id, String itemCode, String productName) {}

    /** @param locationType {@code INTERNAL}·{@code REPAIR}·{@code LOAN_OUT}·{@code CUSTOMER_SITE} */
    public record LocationRef(UUID id, String locationCode, String locationName, String locationType) {}

    public record WarehouseRef(UUID id, String warehouseCode, String warehouseName) {}

    /** 품목군. */
    public record CategoryRef(UUID id, String code, String name) {}

    public record PartnerRef(UUID id, String partnerName) {}

    public record UserRef(UUID id, String name) {}

    /** @param serialNo 미확인 장비면 null */
    public record EquipmentRef(UUID id, String serialNo) {}

    /** 줄이 속한 처리 묶음. */
    public record TransactionRef(
            UUID id, String transactionNo, TransactionType transactionType, LocalDate businessDate, String status) {}

    /** 처리를 만든 업무 기록(예: 거래 문서). */
    public record SourceRef(String type, UUID id) {}

    /**
     * 이 처리의 줄을 취소한 처리.
     *
     * @param lineNo 취소된 이 처리의 줄 번호
     */
    public record ReversedBy(UUID transactionId, int lineNo) {}

    /** 이 처리를 정정해 다시 기록한 처리. */
    public record CorrectedBy(UUID transactionId, String transactionNo) {}

    public record ProjectRef(UUID id, String projectCode, String projectName) {}

    /**
     * 처리가 자동으로 푼 배정(#88, INV-81).
     *
     * @param quantity 풀린 수량
     */
    public record ReleasedAllocationRef(UUID id, ProjectRef project, ProductRef product, int quantity) {}
}
