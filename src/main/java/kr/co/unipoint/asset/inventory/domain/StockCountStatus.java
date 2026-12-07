package kr.co.unipoint.asset.inventory.domain;

/** 실사 상태 (재고 원장 처리 규칙 12.1, 테이블 정의서 4.5). 진행 중(IN_PROGRESS)·승인 대기(REVIEW)인 실사의 범위는 잠긴다(INV-48). */
public enum StockCountStatus {
    /** 준비: 범위·기준일·담당자를 정했고 아직 잠그지 않음. */
    PREPARED,
    /** 진행 중: 범위를 잠그고 수량을 센다. */
    IN_PROGRESS,
    /** 차이 승인 대기. 반려하면 진행 중으로 돌아간다(#61). */
    REVIEW,
    /** 끝남: 차이를 반영했거나 차이가 없었다(#85). */
    APPROVED,
    /** 취소. 실사는 삭제하지 않는다(#85). */
    CANCELLED
}
