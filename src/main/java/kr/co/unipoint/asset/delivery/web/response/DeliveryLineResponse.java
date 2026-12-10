package kr.co.unipoint.asset.delivery.web.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;
import kr.co.unipoint.asset.delivery.application.DeliveryView.EquipmentRef;
import kr.co.unipoint.asset.delivery.application.DeliveryView.ProductRef;
import kr.co.unipoint.asset.delivery.application.DeliveryView.PurchaseLineRef;
import kr.co.unipoint.asset.delivery.application.DeliveryView.SalesLineRef;

/**
 * 응답 객체 {@code Delivery}의 품목.
 *
 * @param salesLine 매출 문서 품목
 * @param purchaseLine 직납이면 공급사 발주 품목
 * @param loanLineId 차입 직납이면 대차 품목
 * @param equipment 시리얼 장비 줄이면 그 장비(수량 1). 아니면 null
 */
public record DeliveryLineResponse(
        UUID id,
        int lineNo,
        ProductRef product,
        int quantity,
        int returnedQuantity,
        SalesLineRef salesLine,
        @JsonInclude(JsonInclude.Include.NON_NULL) PurchaseLineRef purchaseLine,
        @JsonInclude(JsonInclude.Include.NON_NULL) UUID loanLineId,
        EquipmentRef equipment) {}
