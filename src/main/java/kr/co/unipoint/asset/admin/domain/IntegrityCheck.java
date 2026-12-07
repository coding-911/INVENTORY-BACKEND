package kr.co.unipoint.asset.admin.domain;

import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 정합성 점검 항목 (불변 조건 10절 C1~C16). 이름은 화면에 그대로 보인다. 점검마다 결과 detail에서 화면에 보일 값과 그 이름을 둔다(나머지는
 * 대상을 찾는 id).
 */
public enum IntegrityCheck {
    C1("현재 재고 = 원장 합계", "balanceQuantity", "현재 재고", "ledgerQuantity", "원장 합계"),
    C2("시리얼 장비 원장 합계는 0 또는 1", "quantity", "원장 합계"),
    C3("시리얼 장비가 두 곳 이상에 있음", "places", "있는 곳"),
    C4("쌍 처리의 수량 합은 0", "quantity", "수량 합"),
    C5("보유 재고 배정 합계 ≤ 자사 창고 정상 재고", "allocated", "배정 합계", "available", "정상 재고"),
    C6("초기 재고는 모두 기준일 날짜", "businessDate", "처리 날짜", "cutoverDate", "기준일"),
    C7("기준일 이전 납품 장비의 납품일은 기준일 이전", "deliveredOn", "납품일"),
    C8("대여료 기록 위치"),
    C9("거래 품목의 처리된 수량 = 원본 기록 합계", "stored", "처리된 수량", "expected", "원본 기록 합계"),
    C10(
            "배정 소진 수량 = 소진 이력 합계",
            "status",
            "상태",
            "quantity",
            "배정 수량",
            "consumedQuantity",
            "소진 수량",
            "consumedByEvents",
            "소진 이력 합계"),
    C11("납품 품목의 반품 수량 = 반품 기록 합계", "returnedQuantity", "반품 수량", "returnedByRecords", "반품 기록 합계"),
    C12(
            "장비 상태·현재 위치·소유 = 원장 위치",
            "status",
            "장비 상태",
            "expectedPlace",
            "있어야 할 곳",
            "locationType",
            "원장 위치 종류",
            "stockCondition",
            "원장 재고 상태",
            "quantity",
            "원장 수량"),
    C13("대차 품목의 정산 수량 = 정산 기록 합계", "settledQuantity", "정산 수량", "settledByRecords", "정산 기록 합계"),
    C14("검수 대기 배정 합계 ≤ 자사 창고 검수 대기 재고", "receivedAllocated", "검수 대기 배정", "inspectionStock", "검수 대기 재고"),
    C15("대차 품목의 정산 수량 ≤ 받은·내보낸 수량", "movedQuantity", "받은·내보낸 수량", "settledQuantity", "정산 수량"),
    C16("마감 스냅샷 = 그달 말일까지의 원장 합계", "snapshotQuantity", "스냅샷 수량", "ledgerQuantity", "원장 합계");

    private final String title;
    /** detail 키, 화면 이름, detail 키, 화면 이름 … (보일 순서). */
    private final String[] fields;

    IntegrityCheck(String title, String... fields) {
        this.title = title;
        this.fields = fields;
    }

    public String title() {
        return title;
    }

    /** 결과 detail을 "현재 재고 17 · 원장 합계 12"처럼 한 줄로. 값이 없는 칸은 뺀다. */
    public String summarize(Map<String, Object> detail) {
        return Stream.iterate(0, i -> i < fields.length, i -> i + 2)
                .filter(i -> detail.get(fields[i]) != null)
                .map(i -> fields[i + 1] + " " + detail.get(fields[i]))
                .collect(Collectors.joining(" · "));
    }
}
