package kr.co.unipoint.asset.delivery.application;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.delivery.domain.DeliveryRoute;
import kr.co.unipoint.asset.delivery.domain.DeliveryStatus;

/**
 * 납품 회차 (응답 객체 {@code Delivery}, API 명세서 3절). 참조 record는 응답에서도 그대로 쓴다. OpenAPI 스키마 이름이 클래스 이름이라 다른 모듈의 같은 이름
 * 참조와 필드를 똑같이 둔다. 대차 칸은 그 기능(3단계)에서 더한다.
 *
 * @param bundle 구성 묶음 납품이면 그 묶음. 아니면 null
 * @param bundleSetQuantity 구성 묶음 납품의 세트 수. 아니면 null
 * @param componentShortage 구성품을 세트당 수량 × 세트 수보다 줄여 보낸 묶음 납품인지(#90)
 * @param bundleComponents 구성 묶음 납품 때의 구성. 아니면 빈 목록
 * @param transactionId 창고 출고 처리 묶음. 직납이면 null
 * @param cancelReason 취소한 직납의 사유. 아니면 null
 * @param version 직납 회차 취소에 보내는 낙관적 잠금 버전
 * @param returns 반품 기록(상세 조회만). 목록이면 null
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
        BundleRef bundle,
        Integer bundleSetQuantity,
        boolean componentShortage,
        List<Component> bundleComponents,
        DeliveryStatus status,
        UUID transactionId,
        String note,
        String cancelReason,
        int version,
        List<Line> lines,
        List<Return> returns) {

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
                bundle,
                bundleSetQuantity,
                componentShortage,
                bundleComponents,
                status,
                transactionId,
                note,
                cancelReason,
                version,
                value,
                returns);
    }

    public DeliveryView withBundleComponents(List<Component> value) {
        return new DeliveryView(
                id,
                deliveryNo,
                project,
                salesDocument,
                customer,
                deliveryDate,
                place,
                route,
                bundle,
                bundleSetQuantity,
                componentShortage,
                value,
                status,
                transactionId,
                note,
                cancelReason,
                version,
                lines,
                returns);
    }

    public DeliveryView withReturns(List<Return> value) {
        return new DeliveryView(
                id,
                deliveryNo,
                project,
                salesDocument,
                customer,
                deliveryDate,
                place,
                route,
                bundle,
                bundleSetQuantity,
                componentShortage,
                bundleComponents,
                status,
                transactionId,
                note,
                cancelReason,
                version,
                lines,
                value);
    }

    /**
     * @param salesLine 매출 문서 품목
     * @param purchaseLine 직납이면 공급사 발주 품목. 아니면 null
     * @param loanLineId 차입 직납이면 대차 품목. 아니면 null
     * @param equipment 시리얼 장비 줄이면 그 장비(수량 1). 아니면 null
     */
    public record Line(
            UUID id,
            int lineNo,
            ProductRef product,
            int quantity,
            int returnedQuantity,
            SalesLineRef salesLine,
            PurchaseLineRef purchaseLine,
            UUID loanLineId,
            EquipmentRef equipment) {}

    /** @param transactionId 반품을 받은 처리 묶음 */
    public record Return(UUID deliveryLineId, int quantity, LocalDate returnDate, String reason, UUID transactionId) {}

    /** 직납한 발주 품목. */
    public record PurchaseLineRef(UUID id, int lineNo, UUID documentId, String documentNo) {}

    public record BundleRef(UUID id, String bundleCode, String bundleName) {}

    /** 구성 묶음의 구성품과 세트당 수량. 구성 묶음 응답의 {@code Component}와 같은 모양이다. */
    public record Component(ProductRef product, int quantityPerSet) {}

    public record ProjectRef(UUID id, String projectCode, String projectName) {}

    public record SalesDocumentRef(UUID id, String documentNo) {}

    public record SalesLineRef(UUID id, int lineNo) {}

    public record PartnerRef(UUID id, String partnerName) {}

    /** @param unit 제품 단위(예: EA) */
    public record ProductRef(UUID id, String itemCode, String productName, String unit) {}

    /** @param serialNo 미확인이면 null */
    public record EquipmentRef(UUID id, String serialNo) {}
}
