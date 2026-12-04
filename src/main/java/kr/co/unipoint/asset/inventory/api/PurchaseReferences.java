package kr.co.unipoint.asset.inventory.api;

import java.util.UUID;

/**
 * 발주 외 입고가 참조하는 발주 확인 (재고 원장 처리 규칙 #12·#82). inventory는 거래 문서를 볼 수 없으므로 이 인터페이스를 두고 위 모듈(project)이 구현한다
 * (docs/dev/directory-structure.md 5절 규칙 7). 참조만 남기고 발주 잔량은 바꾸지 않는다.
 */
public interface PurchaseReferences {

    /** 처리 묶음 출처 유형: 거래 문서. 발주 입고와 같은 값이다. */
    String SOURCE_TRADE_DOCUMENT = "TRADE_DOCUMENT";

    /**
     * 매입·선발주 문서이고 지워지지 않았는지 본다. 문서 행을 공유 잠금(FOR SHARE)해 처리 중 문서가 지워지지 않게 한다. 문서 상태(완료·잔량 마감 포함)와 거래처는 보지
     * 않는다. 호출하는 쪽 트랜잭션 안에서 부른다.
     */
    boolean lockPurchase(UUID tradeDocumentId);
}
