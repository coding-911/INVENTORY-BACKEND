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

    /**
     * 제품. Item Code·제품명은 지금 값이다(원장 줄의 사본은 따로 있다).
     *
     * @param unit 제품 단위(예: EA)
     */
    public record ProductRef(UUID id, String itemCode, String productName, String unit) {}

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

    /**
     * 처리를 만든 업무 기록(예: 거래 문서).
     *
     * @param type {@code TRADE_DOCUMENT}·{@code PROJECT}·{@code LOAN_DOCUMENT}·{@code STOCK_TRANSACTION}·{@code STOCK_COUNT}
     * @param label 사람이 읽는 이름: 문서 번호·"프로젝트 코드 이름"·대차 번호·원래 처리 번호·실사 번호. 거래 문서에 번호가 없거나 기록을 못 찾으면 null
     */
    public record TransactionSourceRef(String type, UUID id, String label) {

        public TransactionSourceRef withLabel(String value) {
            return new TransactionSourceRef(type, id, value);
        }
    }

    /**
     * 묶음의 줄 수와 수량(목록의 "수량" 열).
     *
     * @param increase 늘어난(양수) 줄의 수량 합
     * @param decrease 줄어든(음수) 줄의 수량 합(양수로)
     */
    public record TransactionQuantity(int lineCount, int increase, int decrease) {}

    /**
     * 이 처리의 줄을 취소한 처리.
     *
     * @param lineNo 취소된 이 처리의 줄 번호
     */
    public record ReversedBy(UUID transactionId, int lineNo) {}

    /** 이 처리를 정정해 다시 기록한 처리. */
    public record CorrectedBy(UUID transactionId, String transactionNo) {}

    public record ProjectRef(UUID id, String projectCode, String projectName) {}

    /** 차입 상환 배정의 대상 차입 문서. */
    public record LoanDocumentRef(UUID id, String loanNo) {}

    /**
     * 이 처리가 소진·전환하거나 자동으로 푼 배정(#88, INV-81). 처리 취소로 되돌린 만큼은 뺀다(다 되돌렸으면 없다).
     *
     * @param id 배정. 전환이면 전환 뒤 배정
     * @param action {@code CONSUME}(출고 소진)·{@code CONVERT}(입고·검수 전환)·{@code RELEASE}(자동 해제)
     * @param targetType {@code PROJECT}면 {@code project}, {@code LOAN_REPAY}(차입 상환)면 {@code loanDocument}
     * @param sourceType 배정의 출처({@code STOCK}·{@code RECEIVED}·{@code PLANNED})
     * @param fromSourceType 전환만: 전환 전 배정의 출처
     */
    public record TransactionAllocationRef(
            UUID id,
            String action,
            String targetType,
            ProjectRef project,
            LoanDocumentRef loanDocument,
            String sourceType,
            String fromSourceType,
            ProductRef product,
            int quantity) {}
}
