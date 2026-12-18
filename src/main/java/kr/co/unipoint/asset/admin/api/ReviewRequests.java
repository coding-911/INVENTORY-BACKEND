package kr.co.unipoint.asset.admin.api;

import java.util.List;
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

    /** 폐기 승인 (재고 원장 처리 규칙 5.6, INV-77). 대상은 승인 대기 처리 묶음. 승인하면 그날로 원장에 반영한다. */
    String DISPOSAL = "DISPOSAL";

    /** 실사 차이 승인 (재고 원장 처리 규칙 #36·#85). 대상은 실사. */
    String COUNT_DIFFERENCE = "COUNT_DIFFERENCE";

    /** 대여 승인 (INV-41). 대상은 대차 문서. 승인되기 전에는 대여 출고를 할 수 없다. */
    String LOAN_OUT = "LOAN_OUT";

    /**
     * 동급 모델 정산 승인 (#40, INV-62). 대상은 대차 문서(문서마다 대기 중인 요청은 하나). 승인하면 그날 날짜로 다시 검사해 재고와 정산 수량에 반영한다.
     */
    String EQUIVALENT_SETTLEMENT = "EQUIVALENT_SETTLEMENT";

    /** 대차 기한 변경 사후 확인 (#72, INV-77). 대상은 대차 문서. */
    String LOAN_DUE_CHANGE = "LOAN_DUE_CHANGE";

    /** 대상 유형: 대차 문서. */
    String TARGET_LOAN_DOCUMENT = "LOAN_DOCUMENT";

    /** 대상 유형: 실사. */
    String TARGET_STOCK_COUNT = "STOCK_COUNT";

    /** 대상 유형: 장비. */
    String TARGET_EQUIPMENT = "EQUIPMENT";

    /** 대상 유형: 처리 묶음. */
    String TARGET_STOCK_TRANSACTION = "STOCK_TRANSACTION";

    /**
     * 승인자를 확인한다. 비었으면 400 {@code reviewerId REQUIRED}, {@code APPROVE} 권한이 있는 사용 중인 계정이 아니면 400 {@code reviewerId
     * NOT_APPROVER}. 요청자 본인도 고를 수 있다. 업무 처리 전에 불러 입력 오류를 먼저 알린다.
     */
    void checkReviewer(UUID reviewerId);

    /**
     * 확인 요청을 만든다. 새로 만들면 승인자에게 요청 알림({@code REVIEW_REQUESTED})을 만든다. 같은 종류·대상에 대기 중(PENDING)인 요청이 있으면 만들지 않고 그 요청을 그대로 둔다(INV-77). 호출하는 쪽 트랜잭션 안에서 부르고,
     * 같은 대상에 두 요청이 동시에 생기지 않게 대상 행을 먼저 잠가 둔다.
     *
     * @param summary 확인하는 사람이 볼 한 줄 요약
     * @param reviewerId {@link #checkReviewer}로 확인한 승인자. 이미 대기 중인 요청이 있으면 쓰지 않는다
     * @return 만든 요청, 이미 대기 중인 요청이 있으면 그 요청
     */
    UUID requestCheck(
            String requestType, String targetType, UUID targetId, String summary, UUID reviewerId, UUID actorId);

    /**
     * 승인 요청을 만들고 승인자에게 요청 알림({@code REVIEW_REQUESTED})을 만든다. 승인·반려는 {@link ReviewDecided}로 알리고, 요청자(와 함께 받을
     * 사람)에게 승인({@code REVIEW_APPROVED})·반려({@code REVIEW_REJECTED}) 알림을 만든다. 호출하는 쪽 트랜잭션 안에서 부르고, 대상 행을 먼저 잠가 둔다. 같은
     * 종류·대상에 대기 중인 요청이 있으면 만들 수 없다(v2 제약 {@code ux_review_requests_pending}).
     *
     * @param reviewerId {@link #checkReviewer}로 확인한 승인자
     * @param alsoNotifyUserId 승인·반려 알림을 요청자와 함께 받을 사람(실사 차이는 실사 담당자). 그 사람의 알림은 요청이 아니라 대상 자체를 가리킨다. 없으면
     *     null
     */
    UUID requestApproval(
            String requestType,
            String targetType,
            UUID targetId,
            String summary,
            UUID reviewerId,
            UUID alsoNotifyUserId,
            UUID actorId);

    /**
     * 대상이 취소되거나 다시 세야 해서 대기 중인 승인 요청을 닫는다(반려로 끝내고 사유를 남긴다). 새 알림과 {@link ReviewDecided}는 만들지 않고, 그 요청의 요청
     * 알림({@code REVIEW_REQUESTED})은 읽음으로 바꾼다. 대기 중인 요청이 없으면 아무것도 하지 않는다.
     */
    void withdraw(String requestType, String targetType, UUID targetId, String reason, UUID actorId);

    /**
     * 대상의 요청을 종류마다 가장 최근 것 하나씩, 최근에 요청한 것부터 준다. 대상 상세 화면이 대기·승인·반려 결과와 사유를 보이는 데 쓴다. 목록 조회에는 쓰지 않는다. 요청이
     * 없으면 빈 목록.
     */
    List<ReviewSummary> latestByTarget(String targetType, UUID targetId);
}
