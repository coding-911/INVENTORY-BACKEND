package kr.co.unipoint.asset.admin.api;

import java.util.UUID;

/**
 * 승인·확인 요청 만들기 (docs/dev/directory-structure.md 5절: 다른 모듈은 admin의 api로 요청을 만든다). 구현은 admin. 승인·반려 결과는
 * {@link ReviewDecided} 이벤트로 알린다.
 */
public interface ReviewRequests {

    /** 시리얼 수정 사후 확인 (재고 원장 처리 규칙 #87). 대상은 장비. */
    String SERIAL_CHANGE = "SERIAL_CHANGE";

    /** 발주 외 입고 사후 확인 (재고 원장 처리 규칙 #9). 대상은 처리 묶음. */
    String UNPLANNED_RECEIPT = "UNPLANNED_RECEIPT";

    /** 대상 유형: 장비. */
    String TARGET_EQUIPMENT = "EQUIPMENT";

    /** 대상 유형: 처리 묶음. */
    String TARGET_STOCK_TRANSACTION = "STOCK_TRANSACTION";

    /**
     * 확인 요청을 만든다. 같은 종류·대상에 대기 중(PENDING)인 요청이 있으면 만들지 않고 그 요청을 그대로 둔다(INV-77). 호출하는 쪽 트랜잭션 안에서 부르고,
     * 같은 대상에 두 요청이 동시에 생기지 않게 대상 행을 먼저 잠가 둔다.
     *
     * @param summary 확인하는 사람이 볼 한 줄 요약
     * @return 만든 요청, 이미 대기 중인 요청이 있으면 그 요청
     */
    UUID requestCheck(String requestType, String targetType, UUID targetId, String summary, UUID actorId);
}
