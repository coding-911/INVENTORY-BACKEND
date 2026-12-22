package kr.co.unipoint.asset.admin.application;

/**
 * 통합 변경 이력의 대상 (API 목록 "변경 이력 조회 (통합)"). 사람이 기록을 바꾼 것만 모은다. 재고 처리에 딸린 이력(원장이 있는 장비 이력, 처리로 생긴 배정 소진·전환)은 처리
 * 이력에서 본다. 금액 변경은 금액 변경 이력(4단계)에 있다.
 */
public enum ChangeTargetType {
    /** 확정 뒤 문서·품목 변경, 잔량 마감, 취소, 삭제·복구. targetId는 문서 */
    TRADE_DOCUMENT,
    /** 대차 문서 변경, 기한, 정산 방식, 승인 요청, 삭제·복구. targetId는 대차 문서 */
    LOAN,
    /** Item Code·제품명·시리얼 관리·사용 여부. targetId는 제품 */
    PRODUCT,
    /** 시리얼 수정·확인, 메모, 현장 수리. targetId는 장비 */
    EQUIPMENT,
    /** 보증 시작일·만료일. targetId는 장비 */
    WARRANTY,
    /** 배정·변경·해제·옮김. targetId는 배정 */
    ALLOCATION,
    /** 월 마감·해제. targetId는 없고 targetLabel이 달(YYYY-MM) */
    PERIOD,
    /** 계정의 역할 배정(값은 역할 이름)·사용 여부. targetId는 계정 */
    USER,
    /** 역할의 권한(권한 코드를 쉼표로 이은 목록). targetId는 역할 */
    ROLE
}
