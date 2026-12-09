package kr.co.unipoint.asset.delivery.web.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.delivery.application.DeliveryView.BundleRef;
import kr.co.unipoint.asset.delivery.application.DeliveryView.Component;
import kr.co.unipoint.asset.delivery.application.DeliveryView.PartnerRef;
import kr.co.unipoint.asset.delivery.application.DeliveryView.ProjectRef;
import kr.co.unipoint.asset.delivery.application.DeliveryView.Return;
import kr.co.unipoint.asset.delivery.application.DeliveryView.SalesDocumentRef;
import kr.co.unipoint.asset.delivery.domain.DeliveryRoute;
import kr.co.unipoint.asset.delivery.domain.DeliveryStatus;

/**
 * 응답 객체 {@code Delivery} (API 명세서 3절). 대차 칸은 그 기능(3단계)에서 더한다.
 *
 * @param bundle 구성 묶음 납품이면 그 묶음(코드·이름은 지금 값). 아니면 null
 * @param bundleSetQuantity 구성 묶음 납품의 세트 수. 아니면 null
 * @param componentShortage 구성품을 세트당 수량 × 세트 수보다 줄여 보낸 묶음 납품("구성품 부족", #90). 덜 보낸 수량은 매출 잔량으로 남는다
 * @param bundleComponents 구성 묶음 납품 때의 구성(구성품·세트당 수량). 묶음 구성이 나중에 바뀌어도 그대로다. 묶음 납품이 아니면 빈 목록
 * @param deliveryDate 납품일
 * @param place 납품 장소
 * @param transactionId 창고 출고 처리 묶음. 직납이면 null
 * @param cancelReason 취소한 직납의 사유
 * @param version 직납 회차 취소에 보낸다
 * @param returns 반품 기록(상세 조회만)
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
        BundleRef bundle,
        Integer bundleSetQuantity,
        boolean componentShortage,
        List<Component> bundleComponents,
        DeliveryStatus status,
        UUID transactionId,
        String note,
        @JsonInclude(JsonInclude.Include.NON_NULL) String cancelReason,
        int version,
        List<DeliveryLineResponse> lines,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<Return> returns) {}
