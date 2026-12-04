package kr.co.unipoint.asset.delivery.web.response;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.delivery.application.DeliveryView.PartnerRef;
import kr.co.unipoint.asset.delivery.application.DeliveryView.ProjectRef;
import kr.co.unipoint.asset.delivery.application.DeliveryView.SalesDocumentRef;
import kr.co.unipoint.asset.delivery.domain.DeliveryRoute;
import kr.co.unipoint.asset.delivery.domain.DeliveryStatus;

/**
 * 응답 객체 {@code Delivery} (API 명세서 3절). 묶음 납품·직납·대차·반품 칸은 그 기능(3단계)에서 더한다.
 *
 * @param deliveryDate 납품일
 * @param place 납품 장소
 * @param transactionId 창고 출고 처리 묶음. 직납이면 null
 */
public record DeliveryResponse(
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
        List<DeliveryLineResponse> lines) {}
