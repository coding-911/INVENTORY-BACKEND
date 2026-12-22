package kr.co.unipoint.asset.inventory.api;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * 업무 모듈이 재고를 움직일 때 부르는 처리 (docs/dev/directory-structure.md 5절 규칙 1: 원장은 inventory만 쓴다). 업무 모듈의 문서·잔량 검사는 부르는
 * 쪽이 하고, 여기서는 업무 날짜·실사 잠금·제품·위치·시리얼을 보고 원장을 쓴다. 모두 호출하는 쪽 트랜잭션 안에서 부른다. 막히면 예외를 던지고 처리 전체가 저장되지
 * 않는다(INV-07).
 */
public interface InventoryCommands {

    /**
     * 발주 입고 (유형 RECEIPT). 자사 소유로 자사 창고 위치에 넣는다. 시리얼 제품은 수량만큼 장비를 만들고 원장 줄은 장비마다 +1이다. 원장 줄에 거래 품목을 적는다.
     *
     * <p>검사 순서: 업무 날짜 → 제품(없음 400, 사용 중지 {@code PRODUCT_INACTIVE}) → 시리얼 수({@code SERIAL_COUNT_MISMATCH}) → 위치(없음·자사 창고
     * 아님 400, 사용 중지 {@code LOCATION_INACTIVE}) → 실사 잠금 → 시리얼 겹침({@code SERIAL_DUPLICATE}). 오류의 필드 이름은 {@code lines[i]}로
     * 요청 줄 순서를 따른다.
     *
     * @param canCorrectRecords {@code RECORD_CORRECT}가 있으면 7일보다 지난 날짜와 실사 중 범위도 된다
     * @return 만든 처리 묶음 id
     */
    UUID receive(Receipt receipt, String requestId, boolean canCorrectRecords, UUID actorId);

    /**
     * 창고 출고 (유형 ISSUE). 자사 창고 위치의 정상 재고를 줄인다. 시리얼 제품은 고른 장비마다 −1 줄을 만들고 장비를 납품 완료로 바꾼다(납품처·프로젝트를
     * 적는다). 원장 줄에 거래 품목을 적는다.
     *
     * <p>검사 순서: 업무 날짜 → 소유 칸(400) → 제품(없음 400) → 시리얼 장비 수({@code SERIAL_COUNT_MISMATCH}) → 위치(없음·자사 창고 아님 400) → 실사
     * 잠금 → 배정 소진(그 프로젝트의 장비 배정 → 수량 배정, 오래된 것부터. 다른 프로젝트에 배정된 장비는 {@code ALLOCATED_TO_OTHER_PROJECT}) → 현재
     * 재고({@code STOCK_INSUFFICIENT}·{@code STOCK_NEGATIVE_ON_PAST_DATE}, 남은 정상 재고가 다른 배정보다 적으면 {@code
     * ALLOCATED_TO_OTHER_PROJECT}) → 장비({@code EQUIPMENT_STATE_INVALID}·{@code EQUIPMENT_DATE_ORDER}) → 타사 소유면 ③ 원물 반환 차입분이
     * 아닌지({@code LOAN_NO_PERMANENT_DELIVERY}, {@link LoanStock#checkPermanentOut}). 오류의 필드 이름은 {@code lines[i]}로 요청 줄 순서를 따른다.
     *
     * @param canCorrectRecords {@code RECORD_CORRECT}가 있으면 7일보다 지난 날짜와 실사 중 범위도 된다
     * @return 만든 처리 묶음 id
     */
    UUID issue(Issue issue, String requestId, boolean canCorrectRecords, UUID actorId);

    /**
     * 임시 설치 납품 전환 (유형 ISSUE, 재고 원장 처리 규칙 13.9). 정산 방식을 ③에서 ①②로 바꿀 때 고객사 현장에 임시 설치된 타사 소유 재고를 그 자리에서 납품으로
     * 내보낸다. {@link #issue}와 같고, 위치는 고객사 현장(아니면 400 {@code NOT_CUSTOMER_SITE}), 소유는 타사여야 한다.
     */
    UUID issueFromSite(Issue issue, String requestId, boolean canCorrectRecords, UUID actorId);

    /**
     * 고객 반품 받기 (유형 CUSTOMER_RETURN, 재고 원장 처리 규칙 5.1). 돌아온 물건을 자사 창고 위치에 검수 대기로 넣는다(원래 소유 그대로). 시리얼 장비는 납품
     * 완료에서 검수 대기가 되고 납품처·프로젝트가 비워진다. 원장 줄에 매출 품목을 적는다(기준일 이전 납품이면 없음). 처리 묶음의 출처는 프로젝트, 상대 거래처는 납품처다.
     *
     * <p>검사 순서: 업무 날짜 → 제품(없음 400, 시리얼 제품은 장비 줄 수량 1) → 위치(없음·자사 창고 아님 400, 사용 중지 {@code LOCATION_INACTIVE}) →
     * 장비({@code EQUIPMENT_STATE_INVALID}: 납품 완료가 아니거나 다른 제품·프로젝트·납품처, {@code EQUIPMENT_DATE_ORDER}) → 소유(한 출고 줄에 소유가
     * 둘 이상이면 400) → 실사 잠금. 소유를 알아야 재고 키가 정해지므로 장비를 실사 잠금보다 먼저 본다.
     *
     * @return 만든 처리 묶음 id
     */
    UUID customerReturn(CustomerReturn customerReturn, String requestId, boolean canCorrectRecords, UUID actorId);

    /**
     * 교체해 주기 (유형 EXCHANGE, 재고 원장 처리 규칙 5.5, INV-07). 건마다 회수 장비를 자사 창고에 검수 대기로 넣고(+1) 대체 장비를 자사 창고 정상 재고에서
     * 내보낸다(−1, 같은 pairId). 대체 장비는 원래 장비의 프로젝트·납품처로 납품 완료가 되고, 원래 장비는 대체 장비와 이어진다. 보증은 원래 장비에서 승계하거나 정한
     * 기간으로 만든다. 처리 묶음의 출처는 프로젝트, 상대 거래처는 납품처다. 매출 문서는 바꾸지 않는다.
     *
     * <p>검사 순서: 업무 날짜 → 회수 장비(납품 완료 아님 {@code EQUIPMENT_STATE_INVALID}, 건마다 프로젝트·납품처가 다르면 400) → 대체 장비(같은 장비 400,
     * 다른 제품 400, 자사 창고 정상 재고가 아니면 {@code EQUIPMENT_STATE_INVALID}) → 위치(받을 위치: 없음·자사 창고 아님 400, 사용 중지 {@code
     * LOCATION_INACTIVE}) → 실사 잠금 → 현재 재고(정상 재고가 배정보다 적어지면 {@code ALLOCATION_SHORTAGE}) → 장비 날짜({@code
     * EQUIPMENT_DATE_ORDER}, 배정된 대체 장비는 같은 프로젝트 배정이라도 {@code ALLOCATION_SHORTAGE}) → 타사 소유 대체 장비면 ③ 원물 반환 차입분이
     * 아닌지({@code LOAN_NO_PERMANENT_DELIVERY}).
     *
     * @return 만든 처리 묶음 id
     */
    UUID exchange(Exchange exchange, String requestId, boolean canCorrectRecords, UUID actorId);

    /**
     * 공급사에 반품 (유형 SUPPLIER_RETURN, 재고 원장 처리 규칙 5.3). 자사 창고 위치의 자사 소유 정상·검수 대기·불량 재고를 줄인다(발주 외 입고는 검수 대기로 들어오므로 검수 전에도 돌려보낸다). 시리얼 장비는 공급사 반품으로 끝난다.
     * 원장 줄에 매입 품목을 적는다(발주 외 입고면 없음). 처리 묶음의 출처는 거래 문서 또는 발주 외 입고 묶음이고 사유 코드를 남긴다.
     *
     * <p>검사 순서: 업무 날짜 → 출처(발주 외 입고: 없음·발주 외 입고가 아님 400) → 줄(수리 중 400) → 제품(없음 400) → 시리얼 장비 수({@code
     * SERIAL_COUNT_MISMATCH}) → 위치(없음·자사 창고 아님 400) → 실사 잠금 → 돌려보낼 수 있는 수량(그 품목·입고로 들어온 수량 − 이미 돌려보낸 수량, 넘으면
     * {@code RETURN_EXCEEDS_DELIVERED}) → 현재 재고({@code STOCK_INSUFFICIENT}·{@code STOCK_NEGATIVE_ON_PAST_DATE}, 정상 재고가 배정보다
     * 적어지면 {@code ALLOCATION_SHORTAGE}) → 장비({@code EQUIPMENT_STATE_INVALID}·{@code EQUIPMENT_DATE_ORDER}, 그 품목·입고로 들어온 장비가
     * 아니면 400, 배정된 장비는 막힘).
     *
     * @return 만든 처리 묶음 id
     */
    UUID supplierReturn(SupplierReturn supplierReturn, String requestId, boolean canCorrectRecords, UUID actorId);

    /**
     * 차입 받기 (유형 LOAN_IN_RECEIPT, 재고 원장 처리 규칙 13.2, #71). 빌려준 업체 소유(타사)로 자사 창고 위치에 넣거나, 고객사 현장 위치에 바로 넣는다(차입 직접
     * 임시 설치: 정상 상태, 장비는 임시 설치·프로젝트 연결). 시리얼 제품은 수량만큼 장비를 만든다. 원장 줄에 대차 품목을 적는다. 처리 묶음의 출처는 대차 문서, 상대
     * 거래처는 빌려준 업체다. 대차 쪽 검사(방향·상태·남은 수량)는 부르는 쪽이 한다.
     *
     * <p>검사 순서: 업무 날짜 → 제품(없음 400, 사용 중지 {@code PRODUCT_INACTIVE}) → 시리얼 수({@code SERIAL_COUNT_MISMATCH}) → 위치(없음 400, 자사
     * 창고·고객사 현장이 아니면 400, 사용 중지 {@code LOCATION_INACTIVE}. 고객사 현장은 {@code toSiteAllowed}가 아니면 {@code
     * LOAN_NO_PERMANENT_DELIVERY}, 정상 상태만, {@code projectId} 필수. 자사 창고는 수리 중 상태 불가) → 실사 잠금 → 시리얼 겹침({@code
     * SERIAL_DUPLICATE}).
     *
     * @return 만든 처리 묶음 id
     */
    UUID loanReceive(LoanReceipt receipt, String requestId, boolean canCorrectRecords, UUID actorId);

    /**
     * 대여 출고 (유형 LOAN_OUT_ISSUE, 재고 원장 처리 규칙 13.3, INV-41). 자사 창고의 자사 정상 재고를 대여처 위치로 옮긴다(짝 줄, 자사 소유 그대로, 정상
     * 상태). 장비는 대여 중이 된다. 원장 줄에 대차 품목을 적는다. 처리 묶음의 출처는 대차 문서, 상대 거래처는 빌려 가는 업체다. 승인·대차 쪽 검사는 부르는 쪽이 한다.
     *
     * <p>검사 순서: 업무 날짜 → 제품(없음 400) → 시리얼 장비 수({@code SERIAL_COUNT_MISMATCH}) → 위치(출발: 없음·자사 창고 아님 400, 도착: 없음·대여처
     * 아님·다른 업체의 대여처 400, 사용 중지 {@code LOCATION_INACTIVE}) → 실사 잠금 → 현재 재고({@code STOCK_INSUFFICIENT}·{@code
     * STOCK_NEGATIVE_ON_PAST_DATE}, 정상 재고가 배정보다 적어지면 {@code ALLOCATION_SHORTAGE}) → 장비({@code EQUIPMENT_STATE_INVALID}·{@code
     * EQUIPMENT_DATE_ORDER}, 배정된 장비는 {@code ALLOCATION_SHORTAGE}).
     *
     * @return 만든 처리 묶음 id
     */
    UUID loanIssue(LoanIssue issue, String requestId, boolean canCorrectRecords, UUID actorId);

    /**
     * 빌려 온 장비 임시 설치 (유형 TEMP_INSTALL, 재고 원장 처리 규칙 13.2 ③, INV-40). 자사 창고에 있는 빌려준 업체 소유 정상 재고를 고객사 현장 위치로 옮긴다(짝
     * 줄, 소유·상태 그대로). 장비는 임시 설치가 되고 프로젝트가 적힌다. 대차 품목의 받은 수량·매출 납품 잔량은 그대로다. 처리 묶음의 출처는 대차 문서다.
     *
     * <p>검사 순서: 업무 날짜 → 제품(없음 400) → 시리얼 장비 수({@code SERIAL_COUNT_MISMATCH}) → 위치(출발: 없음·자사 창고 아님 400, 현장: 없음·고객사
     * 현장 아님 400, 사용 중지 {@code LOCATION_INACTIVE}) → 실사 잠금 → 현재 재고({@code STOCK_INSUFFICIENT}·{@code
     * STOCK_NEGATIVE_ON_PAST_DATE}, 정상 재고가 배정보다 적어지면 {@code ALLOCATION_SHORTAGE}) → 장비({@code EQUIPMENT_STATE_INVALID}·{@code
     * EQUIPMENT_DATE_ORDER}, 배정된 장비는 {@code ALLOCATION_SHORTAGE}).
     *
     * @return 만든 처리 묶음 id
     */
    UUID tempInstall(TempInstall install, String requestId, boolean canCorrectRecords, UUID actorId);

    /**
     * 대차 정산의 재고 처리 (재고 원장 처리 규칙 13.2·13.3). {@link SettlementKind}마다:
     *
     * <ul>
     *   <li>{@code REPAY}(LOAN_IN_REPAY): 자사 창고의 자사 정상 재고를 내보낸다. 그 차입의 차입 상환 배정을 먼저 소진한다
     *   <li>{@code RETURN_BORROWED}(LOAN_IN_RETURN): 빌려준 업체 소유 재고를 자사 창고·수리처·고객사 현장(정상)에서 내보낸다
     *   <li>{@code CONVERT_BORROWED}(OWNERSHIP_TRANSFER): 자사 창고·수리처의 빌려준 업체 소유 재고를 같은 자리·상태에서 자사 소유로 바꾼다(짝 줄)
     *   <li>{@code RETURN_LENT}(LOAN_OUT_RETURN): 그 업체 대여처의 자사 재고를 자사 창고 검수 대기로 옮긴다(짝 줄)
     *   <li>{@code SETTLE_LENT}(LOAN_OUT_SETTLE): 대여처의 자사 재고를 빼고, 받은 같은 모델을 자사 창고 검수 대기(자사 소유)로 넣는다
     *   <li>{@code CONVERT_LENT}(OWNERSHIP_TRANSFER): 대여처의 자사 재고를 뺀다
     * </ul>
     *
     * 나간 장비는 타사로 이전(TRANSFERRED_OUT)으로 끝난다. 처리 묶음의 출처는 대차 문서, 상대 거래처는 그 업체다. 원장 줄에는 대차 품목을 적지 않는다(받은·내보낸 수량을
     * 바꾸지 않는다). 정산 수량·대차 쪽 검사는 부르는 쪽이 한다.
     *
     * <p>검사 순서: 업무 날짜 → 제품(없음 400) → 시리얼 장비 수·받는 시리얼 수({@code SERIAL_COUNT_MISMATCH}) → 위치(없음·맞지 않는 유형 400, 다른 업체의
     * 대여처 {@code PARTNER_MISMATCH}, 도착지 사용 중지 {@code LOCATION_INACTIVE}) → 실사 잠금 → 배정 소진(상환, {@code
     * ALLOCATED_TO_OTHER_PROJECT}) → 현재 재고({@code STOCK_INSUFFICIENT}·{@code STOCK_NEGATIVE_ON_PAST_DATE}, 정상 재고가 배정보다 적어지면
     * {@code ALLOCATION_SHORTAGE}) → 장비({@code EQUIPMENT_STATE_INVALID}·{@code EQUIPMENT_DATE_ORDER}) → 시리얼 겹침({@code
     * SERIAL_DUPLICATE}).
     *
     * @return 만든 처리 묶음 id
     */
    UUID loanSettle(LoanSettlement settlement, String requestId, boolean canCorrectRecords, UUID actorId);

    /**
     * 처리 정정 (재고 원장 처리 규칙 2절 "정정", 10절). 원래 묶음의 아직 취소하지 않은 줄을 모두 취소하고({@code requestId + ":reversal"}), {@code
     * redo}로 원래 유형의 처리를 다시 기록한 뒤 그 묶음이 원래 묶음을 가리키게 한다. 취소 검사·오류는 처리 취소와 같다. 원래 묶음이 없거나 유형이 다르면 404.
     *
     * @param transactionType 원래 묶음의 처리 유형(예: {@code RECEIPT})
     * @param canAdjust {@code STOCK_ADJUST}가 있는지(초기 재고 정정)
     * @param redo 취소 뒤 다시 기록하고 만든 처리 묶음 id를 돌려준다
     */
    Corrected correct(
            UUID transactionId,
            String transactionType,
            String reason,
            String requestId,
            boolean canCorrectRecords,
            boolean canAdjust,
            UUID actorId,
            Function<Correction, UUID> redo);

    /**
     * 정정의 취소 결과. 다시 기록할 때 쓴다.
     *
     * @param sourceId 원래 묶음의 출처(거래 문서). 없으면 null
     * @param tradeLines 거래 품목마다 취소로 되돌린 수량(양수). 잔량 마감된 품목도 이만큼은 다시 처리할 수 있다
     */
    record Correction(UUID transactionId, UUID sourceId, Map<UUID, Integer> tradeLines) {

        public Correction {
            tradeLines = Map.copyOf(tradeLines);
        }
    }

    /** @param reversalId 만든 취소 묶음 @param correctionId 다시 기록한 묶음 */
    record Corrected(UUID reversalId, UUID correctionId) {}

    /**
     * @param sourceType 처리 묶음의 출처 유형(예: {@code TRADE_DOCUMENT})
     * @param counterpartyPartnerId 상대 거래처(공급사)
     * @param referenceNo 거래명세서 번호 같은 바깥 번호
     */
    record Receipt(
            LocalDate businessDate,
            String sourceType,
            UUID sourceId,
            UUID counterpartyPartnerId,
            String referenceNo,
            String note,
            List<ReceiptLine> lines) {

        public Receipt {
            lines = List.copyOf(lines);
        }
    }

    /**
     * @param sourceType 처리 묶음의 출처 유형(예: {@code TRADE_DOCUMENT})
     * @param customerPartnerId 납품처. 처리 묶음의 상대 거래처이고 장비의 납품처가 된다
     * @param projectId 장비가 납품된 프로젝트
     */
    record Issue(
            LocalDate businessDate,
            String sourceType,
            UUID sourceId,
            UUID customerPartnerId,
            UUID projectId,
            String referenceNo,
            String note,
            List<IssueLine> lines) {

        public Issue {
            lines = List.copyOf(lines);
        }
    }

    /** @param equipmentIds 시리얼 제품이면 내보낼 장비(수량만큼). 아니면 비운다 */
    record IssueLine(
            UUID tradeLineId,
            UUID productId,
            UUID locationId,
            OwnerType ownerType,
            UUID ownerPartnerId,
            int quantity,
            List<UUID> equipmentIds) {

        public IssueLine {
            equipmentIds = equipmentIds == null ? List.of() : List.copyOf(equipmentIds);
        }
    }

    /**
     * @param projectId 돌려준 프로젝트. 처리 묶음의 출처
     * @param customerId 납품처. 처리 묶음의 상대 거래처
     * @param locationId 받을 자사 창고 위치
     */
    record CustomerReturn(
            LocalDate businessDate,
            UUID projectId,
            UUID customerId,
            UUID locationId,
            String reason,
            String note,
            List<ReturnLine> lines) {

        public CustomerReturn {
            lines = List.copyOf(lines);
        }
    }

    /**
     * @param tradeLineId 매출 품목. 기준일 이전 납품이면 null
     * @param equipmentId 시리얼 장비 줄이면 그 장비(수량 1), 아니면 null. 소유는 장비에서 읽는다
     * @param issueTransactionId 수량 제품을 내보낸 출고 묶음. 소유는 그 출고 줄에서 읽는다. 직납이면 null(자사 소유)
     * @param field 오류에 쓸 요청 필드 이름(예: {@code lines[0]})
     */
    record ReturnLine(
            UUID tradeLineId, UUID productId, int quantity, UUID equipmentId, UUID issueTransactionId, String field) {}

    record Exchange(LocalDate businessDate, String reason, String note, List<ExchangeItem> items) {

        public Exchange {
            items = List.copyOf(items);
        }
    }

    /**
     * @param receiveLocationId 회수 장비를 받을 자사 창고 위치
     * @param warrantyStart 대체 장비의 보증 시작일. 시작·만료일이 모두 null이면 원래 장비의 보증을 승계한다
     */
    record ExchangeItem(
            UUID returnedEquipmentId,
            UUID receiveLocationId,
            UUID replacementEquipmentId,
            LocalDate warrantyStart,
            LocalDate warrantyEnd) {}

    /**
     * @param sourceType {@code TRADE_DOCUMENT}(매입·선발주 문서) 또는 {@code STOCK_TRANSACTION}(발주 외 입고 묶음)
     * @param supplierId 공급사. 발주 외 입고면 null(그 입고의 상대 거래처를 쓴다)
     * @param reasonCode {@code EXCHANGE_REQUEST}·{@code REFUND}
     */
    record SupplierReturn(
            LocalDate businessDate,
            String sourceType,
            UUID sourceId,
            UUID supplierId,
            String reasonCode,
            String reason,
            String note,
            List<SupplierReturnLine> lines) {

        public SupplierReturn {
            lines = List.copyOf(lines);
        }
    }

    /**
     * @param tradeLineId 매입·선발주 품목. 발주 외 입고면 null
     * @param stockCondition 정상·검수 대기·불량
     * @param equipmentIds 시리얼 제품이면 돌려보낼 장비(수량만큼). 아니면 비운다
     */
    record SupplierReturnLine(
            UUID tradeLineId,
            UUID productId,
            UUID locationId,
            StockCondition stockCondition,
            int quantity,
            List<UUID> equipmentIds) {

        public SupplierReturnLine {
            equipmentIds = equipmentIds == null ? List.of() : List.copyOf(equipmentIds);
        }
    }

    /**
     * @param stockCondition 정상·검수 대기·불량 중 하나
     * @param serialNos 시리얼 제품이면 수량만큼(미확인은 null). 아니면 비운다
     * @param replacesEquipmentIds serialNos와 같은 순서로, 그 장비가 대신하는 장비(교환 요청으로 이 발주에 반품한 장비, 없으면 null). 비우면 모두 없음.
     *     발주 입고에만 넣는다
     */
    record ReceiptLine(
            UUID tradeLineId,
            UUID productId,
            UUID locationId,
            StockCondition stockCondition,
            int quantity,
            List<String> serialNos,
            List<UUID> replacesEquipmentIds) {

        public ReceiptLine {
            serialNos = serialNos == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(serialNos));
            replacesEquipmentIds = replacesEquipmentIds == null
                    ? List.of()
                    : Collections.unmodifiableList(new ArrayList<>(replacesEquipmentIds));
        }

        public ReceiptLine(
                UUID tradeLineId,
                UUID productId,
                UUID locationId,
                StockCondition stockCondition,
                int quantity,
                List<String> serialNos) {
            this(tradeLineId, productId, locationId, stockCondition, quantity, serialNos, List.of());
        }
    }

    /**
     * @param lenderId 빌려준 업체. 받은 재고의 소유 업체이고 처리 묶음의 상대 거래처다
     * @param locationId 자사 창고 위치 또는 고객사 현장 위치
     * @param projectId 고객사 현장으로 받으면 필수(장비의 프로젝트)
     * @param toSiteAllowed 고객사 현장으로 바로 받을 수 있는지(③ 원물 반환 방식, INV-40)
     */
    record LoanReceipt(
            LocalDate businessDate,
            UUID loanDocumentId,
            UUID lenderId,
            UUID locationId,
            UUID projectId,
            boolean toSiteAllowed,
            String note,
            List<LoanReceiptLine> lines) {

        public LoanReceipt {
            lines = List.copyOf(lines);
        }
    }

    /** @param serialNos 시리얼 제품이면 수량만큼(미확인은 null). 아니면 비운다 */
    record LoanReceiptLine(
            UUID loanLineId, UUID productId, StockCondition stockCondition, int quantity, List<String> serialNos) {

        public LoanReceiptLine {
            serialNos = serialNos == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(serialNos));
        }
    }

    /**
     * @param borrowerId 빌려 가는 업체. 대여처 위치의 거래처여야 하고 처리 묶음의 상대 거래처다
     * @param toLocationId 그 업체의 대여처 위치
     */
    record LoanIssue(
            LocalDate businessDate,
            UUID loanDocumentId,
            UUID borrowerId,
            UUID toLocationId,
            String note,
            List<LoanIssueLine> lines) {

        public LoanIssue {
            lines = List.copyOf(lines);
        }
    }

    /** @param equipmentIds 시리얼 제품이면 내보낼 장비(수량만큼). 아니면 비운다 */
    record LoanIssueLine(UUID loanLineId, UUID productId, UUID fromLocationId, int quantity, List<UUID> equipmentIds) {

        public LoanIssueLine {
            equipmentIds = equipmentIds == null ? List.of() : List.copyOf(equipmentIds);
        }
    }

    /**
     * @param lenderId 빌려준 업체. 옮길 재고의 소유 업체이고 처리 묶음의 상대 거래처다
     * @param projectId 임시 설치한 프로젝트(장비에 적는다)
     * @param siteLocationId 고객사 현장 위치
     */
    record TempInstall(
            LocalDate businessDate,
            UUID loanDocumentId,
            UUID lenderId,
            UUID projectId,
            UUID siteLocationId,
            String note,
            List<TempInstallLine> lines) {

        public TempInstall {
            lines = List.copyOf(lines);
        }
    }

    /** 대차 정산의 재고 처리 종류. */
    enum SettlementKind {
        REPAY,
        RETURN_BORROWED,
        CONVERT_BORROWED,
        RETURN_LENT,
        SETTLE_LENT,
        CONVERT_LENT
    }

    /** @param partnerId 상대 업체(빌려준·빌려 간 업체). 처리 묶음의 상대 거래처 */
    record LoanSettlement(
            SettlementKind kind,
            LocalDate businessDate,
            UUID loanDocumentId,
            UUID partnerId,
            String note,
            List<LoanSettlementLine> lines) {

        public LoanSettlement {
            lines = List.copyOf(lines);
        }
    }

    /**
     * @param fromLocationId 나가는 자리. 상환은 자사 창고, 차입 반환은 자사 창고·수리처·고객사 현장, 매입 전환은 자사 창고·수리처, 대여 쪽은 그 업체의 대여처
     * @param toLocationId 대여 회수·현물 회수에서 받을 자사 창고 위치. 아니면 null
     * @param stockCondition 차입 반환·매입 전환에서 나가는 재고 상태. 아니면 무시(정상)
     * @param equipmentIds 시리얼 제품이면 나가는 장비(수량만큼). 아니면 비운다
     * @param serialNos 현물 회수에서 받는 시리얼 제품의 시리얼(수량만큼, 모르면 빈 값). 아니면 비운다
     * @param receivedProductId 현물 회수에서 받는 제품이 나가는 제품과 다르면(승인된 동급 모델) 그 제품. 아니면 null
     */
    record LoanSettlementLine(
            UUID productId,
            UUID fromLocationId,
            UUID toLocationId,
            StockCondition stockCondition,
            int quantity,
            List<UUID> equipmentIds,
            List<String> serialNos,
            UUID receivedProductId) {

        public LoanSettlementLine {
            equipmentIds = equipmentIds == null ? List.of() : List.copyOf(equipmentIds);
            serialNos = serialNos == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(serialNos));
            stockCondition = stockCondition == null ? StockCondition.AVAILABLE : stockCondition;
        }
    }

    /** @param equipmentIds 시리얼 제품이면 옮길 장비(수량만큼). 아니면 비운다 */
    record TempInstallLine(UUID productId, UUID fromLocationId, int quantity, List<UUID> equipmentIds) {

        public TempInstallLine {
            equipmentIds = equipmentIds == null ? List.of() : List.copyOf(equipmentIds);
        }
    }
}
