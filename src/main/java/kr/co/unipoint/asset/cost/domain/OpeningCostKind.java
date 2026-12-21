package kr.co.unipoint.asset.cost.domain;

/**
 * 원장 행에 직접 넣는 입고 단가의 종류 ({@code cost.opening_costs}). 발주가 없어 거래 품목 단가를 쓸 수 없는 입고다: 초기 재고(#81)와 발주 없이 입고(CO4).
 *
 * @param transactionType 단가를 넣을 수 있는 처리 유형
 * @param changeTarget 금액 변경 이력의 대상 유형
 * @param defaultBasis 귀속 기준을 주지 않았을 때. 발주 없이 입고는 입고일로 고정이다
 */
public enum OpeningCostKind {
    OPENING("OPENING", "OPENING_COST", OpeningCostBasis.CUTOVER_DATE, "초기 재고"),
    UNPLANNED_RECEIPT("UNPLANNED_RECEIPT", "UNPLANNED_RECEIPT_COST", OpeningCostBasis.RECEIPT_DATE, "발주 없이 입고");

    private final String transactionType;
    private final String changeTarget;
    private final OpeningCostBasis defaultBasis;
    private final String label;

    OpeningCostKind(String transactionType, String changeTarget, OpeningCostBasis defaultBasis, String label) {
        this.transactionType = transactionType;
        this.changeTarget = changeTarget;
        this.defaultBasis = defaultBasis;
        this.label = label;
    }

    public String transactionType() {
        return transactionType;
    }

    public String changeTarget() {
        return changeTarget;
    }

    public OpeningCostBasis defaultBasis() {
        return defaultBasis;
    }

    public String label() {
        return label;
    }

    /** 이 종류에 쓸 수 있는 귀속 기준인지. 초기 재고는 기준일·직접 입력, 발주 없이 입고는 입고일만. */
    public boolean allows(OpeningCostBasis basis) {
        return this == OPENING ? basis != OpeningCostBasis.RECEIPT_DATE : basis == OpeningCostBasis.RECEIPT_DATE;
    }
}
