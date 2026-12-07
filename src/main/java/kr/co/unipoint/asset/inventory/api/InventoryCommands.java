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
     * ALLOCATED_TO_OTHER_PROJECT}) → 장비({@code EQUIPMENT_STATE_INVALID}·{@code EQUIPMENT_DATE_ORDER}). 오류의 필드 이름은 {@code
     * lines[i]}로 요청 줄 순서를 따른다.
     *
     * @param canCorrectRecords {@code RECORD_CORRECT}가 있으면 7일보다 지난 날짜와 실사 중 범위도 된다
     * @return 만든 처리 묶음 id
     */
    UUID issue(Issue issue, String requestId, boolean canCorrectRecords, UUID actorId);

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
     * @param stockCondition 정상·검수 대기·불량 중 하나
     * @param serialNos 시리얼 제품이면 수량만큼(미확인은 null). 아니면 비운다
     */
    record ReceiptLine(
            UUID tradeLineId,
            UUID productId,
            UUID locationId,
            StockCondition stockCondition,
            int quantity,
            List<String> serialNos) {

        public ReceiptLine {
            serialNos = serialNos == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(serialNos));
        }
    }
}
