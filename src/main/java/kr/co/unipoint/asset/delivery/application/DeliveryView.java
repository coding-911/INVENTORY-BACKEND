package kr.co.unipoint.asset.delivery.application;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.delivery.domain.DeliveryRoute;
import kr.co.unipoint.asset.delivery.domain.DeliveryStatus;

/**
 * 납품 회차 (응답 객체 {@code Delivery}, API 명세서 3절). 참조 record는 응답에서도 그대로 쓴다. OpenAPI 스키마 이름이 클래스 이름이라 다른 모듈의 같은 이름
 * 참조와 필드를 똑같이 둔다. 묶음 납품·직납·대차·반품 칸은 그 기능(3단계)에서 더한다.
 *
 * @param transactionId 창고 출고 처리 묶음. 직납이면 null
 */
public record DeliveryView(
        UUID id,
        String deliveryNo,
        ProjectRef project,
        SalesDocumentRef salesDocument,
        PartnerRef customer,
        LocalDate deliveryDate,
        String place,
        DeliveryRoute route,
        DeliveryStatus status,
        UUID transactionId,
        String note,
        List<Line> lines) {

    public DeliveryView withLines(List<Line> value) {
        return new DeliveryView(
                id,
                deliveryNo,
                project,
                salesDocument,
                customer,
                deliveryDate,
                place,
                route,
                status,
                transactionId,
                note,
                value);
    }

    /**
     * @param salesLine 매출 문서 품목
     * @param equipment 시리얼 장비 줄이면 그 장비(수량 1). 아니면 null
     */
    public record Line(
            UUID id,
            int lineNo,
            ProductRef product,
            int quantity,
            int returnedQuantity,
            SalesLineRef salesLine,
            EquipmentRef equipment) {}

    public record ProjectRef(UUID id, String projectCode, String projectName) {}

    public record SalesDocumentRef(UUID id, String documentNo) {}

    public record SalesLineRef(UUID id, int lineNo) {}

    public record PartnerRef(UUID id, String partnerName) {}

    public record ProductRef(UUID id, String itemCode, String productName) {}

    /** @param serialNo 미확인이면 null */
    public record EquipmentRef(UUID id, String serialNo) {}
}
