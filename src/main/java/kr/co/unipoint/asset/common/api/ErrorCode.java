package kr.co.unipoint.asset.common.api;

import org.springframework.http.HttpStatus;

/**
 * 오류 코드. 응답의 {@code code}로 이름을 그대로 보낸다 (docs/api/api-spec.md 1.4).
 *
 * <p>한 번 정한 이름은 바꾸지 않는다. 업무 코드는 그 코드를 쓰는 API를 만들 때 추가한다.
 */
public enum ErrorCode {
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "입력 내용을 확인해 주세요"),
    CONFIRMATION_REQUIRED(HttpStatus.BAD_REQUEST, "확인이 필요합니다"),
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다"),
    LOGIN_FAILED(HttpStatus.UNAUTHORIZED, "아이디 또는 비밀번호가 맞지 않습니다"),
    PASSWORD_CHANGE_REQUIRED(HttpStatus.FORBIDDEN, "비밀번호를 바꾼 뒤 사용할 수 있습니다"),
    ACCOUNT_INACTIVE(HttpStatus.FORBIDDEN, "사용 중지된 계정입니다. 관리자에게 문의해 주세요"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "권한이 없습니다"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "대상을 찾을 수 없습니다"),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "지원하지 않는 요청 방식입니다"),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "지원하지 않는 요청 형식입니다"),
    VERSION_CONFLICT(HttpStatus.CONFLICT, "다른 사용자가 먼저 수정했습니다. 다시 불러와 주세요"),
    REQUEST_IN_PROGRESS(HttpStatus.CONFLICT, "같은 요청을 처리하고 있습니다"),
    REQUEST_KEY_REUSED(HttpStatus.BAD_REQUEST, "이미 다른 요청에 쓴 키입니다"),
    PASSWORD_MISMATCH(HttpStatus.BAD_REQUEST, "현재 비밀번호가 맞지 않습니다"),
    PASSWORD_UNCHANGED(HttpStatus.BAD_REQUEST, "받은 비밀번호와 다른 비밀번호로 바꿔 주세요"),
    CURRENCY_CODE_DUPLICATE(HttpStatus.BAD_REQUEST, "이미 있는 통화입니다"),
    CATEGORY_CODE_DUPLICATE(HttpStatus.BAD_REQUEST, "이미 있는 품목군 코드입니다"),
    CATEGORY_IN_USE(HttpStatus.BAD_REQUEST, "이 품목군의 제품이 있어 삭제할 수 없습니다"),
    PRODUCT_ITEM_CODE_DUPLICATE(HttpStatus.BAD_REQUEST, "이미 있는 Item Code입니다"),
    PRODUCT_IN_USE(HttpStatus.BAD_REQUEST, "남은 재고·문서·배정·대차가 있어 사용 중지할 수 없습니다"),
    PRODUCT_HAS_HISTORY(HttpStatus.BAD_REQUEST, "이력이 있는 제품은 삭제할 수 없습니다. 사용 중지해 주세요"),
    PRODUCT_SERIAL_LOCKED(HttpStatus.BAD_REQUEST, "이력이 있는 제품은 시리얼 관리 여부를 바꿀 수 없습니다"),
    PRODUCT_CATEGORY_INACTIVE(HttpStatus.BAD_REQUEST, "사용 중지된 품목군입니다"),
    PARTNER_BIZ_NO_DUPLICATE(HttpStatus.BAD_REQUEST, "이미 등록된 사업자등록번호입니다"),
    PARTNER_HAS_HISTORY(HttpStatus.BAD_REQUEST, "이력이 있는 거래처는 삭제할 수 없습니다. 사용 중지해 주세요"),
    WAREHOUSE_CODE_DUPLICATE(HttpStatus.BAD_REQUEST, "이미 있는 창고 코드입니다"),
    WAREHOUSE_IN_USE(HttpStatus.BAD_REQUEST, "이 창고에 위치가 있어 삭제할 수 없습니다"),
    LOCATION_CODE_DUPLICATE(HttpStatus.BAD_REQUEST, "이미 있는 위치 코드입니다"),
    LOCATION_TYPE_RULE(HttpStatus.BAD_REQUEST, "자사 창고 위치는 창고가, 외부 위치는 상대 업체가 필요합니다"),
    LOCATION_HAS_HISTORY(HttpStatus.BAD_REQUEST, "이력이 있는 위치는 삭제할 수 없습니다. 사용 중지해 주세요"),
    LOCATION_WAREHOUSE_INACTIVE(HttpStatus.BAD_REQUEST, "사용 중지된 창고입니다"),
    LOCATION_PARTNER_INACTIVE(HttpStatus.BAD_REQUEST, "사용 중지된 거래처입니다"),
    CURRENCY_KRW_REQUIRED(HttpStatus.BAD_REQUEST, "원화는 끌 수 없습니다"),
    CURRENCY_INACTIVE(HttpStatus.BAD_REQUEST, "사용하지 않는 통화입니다"),
    EXCHANGE_RATE_INVALID(HttpStatus.BAD_REQUEST, "환율이 맞지 않습니다. 원화는 1, 외화는 0보다 커야 합니다"),
    RENTAL_LOAN_REQUIRED(HttpStatus.BAD_REQUEST, "대여료 비용은 빌려 온(차입) 대차 문서를 골라야 합니다"),
    USER_LOGIN_ID_DUPLICATE(HttpStatus.BAD_REQUEST, "이미 있는 로그인 ID입니다"),
    USER_LAST_ADMIN(HttpStatus.BAD_REQUEST, "사용 중인 관리자가 한 명은 있어야 합니다"),
    USER_SELF_CHANGE(HttpStatus.BAD_REQUEST, "자기 계정의 역할·사용 여부는 바꿀 수 없습니다"),
    ROLE_CODE_DUPLICATE(HttpStatus.BAD_REQUEST, "이미 있는 역할 코드입니다"),
    ROLE_NAME_DUPLICATE(HttpStatus.BAD_REQUEST, "이미 있는 역할 이름입니다"),
    ROLE_LOCKED(HttpStatus.BAD_REQUEST, "관리자 역할은 바꾸거나 지울 수 없습니다"),
    ROLE_IN_USE(HttpStatus.BAD_REQUEST, "이 역할을 쓰는 계정이 있어 지울 수 없습니다"),
    ROLE_COST_EDIT_WITHOUT_VIEW(HttpStatus.BAD_REQUEST, "금액 수정에는 금액 보기가 함께 있어야 합니다"),
    BUSINESS_DATE_FUTURE(HttpStatus.BAD_REQUEST, "미래 날짜로는 처리할 수 없습니다"),
    BUSINESS_DATE_TOO_OLD(HttpStatus.BAD_REQUEST, "7일보다 지난 날짜는 기록 정정 권한이 있어야 처리할 수 있습니다"),
    PERIOD_CLOSED(HttpStatus.BAD_REQUEST, "마감된 기간입니다"),
    PERIOD_STATE_INVALID(HttpStatus.BAD_REQUEST, "마감 상태에 맞지 않는 요청입니다"),
    PERIOD_ORDER(HttpStatus.BAD_REQUEST, "앞 달부터 마감하고 뒤 달부터 해제합니다"),
    PERIOD_STOCK_COUNT_OPEN(HttpStatus.BAD_REQUEST, "끝나지 않은 실사가 있어 마감할 수 없습니다"),
    PERIOD_INTEGRITY_OPEN(HttpStatus.BAD_REQUEST, "해결되지 않은 정합성 점검 결과가 있어 마감할 수 없습니다"),
    STOCK_COUNT_LOCKED(HttpStatus.BAD_REQUEST, "실사 중인 위치·제품입니다"),
    STOCK_COUNT_STATE_INVALID(HttpStatus.BAD_REQUEST, "실사 단계에 맞지 않는 요청입니다"),
    STOCK_INSUFFICIENT(HttpStatus.BAD_REQUEST, "재고가 부족합니다"),
    STOCK_NEGATIVE_ON_PAST_DATE(HttpStatus.BAD_REQUEST, "지난 날짜 재고가 음수가 됩니다"),
    ALLOCATION_SHORTAGE(HttpStatus.BAD_REQUEST, "처리하면 정상 재고가 배정보다 적어집니다. 배정을 먼저 조정해 주세요"),
    ALLOCATED_TO_OTHER_PROJECT(HttpStatus.BAD_REQUEST, "다른 프로젝트에 배정된 재고·장비입니다"),
    ALLOCATION_EXCEEDS_AVAILABLE(HttpStatus.BAD_REQUEST, "배정 가능 수량을 넘습니다"),
    ALLOCATION_EXCEEDS_REMAINING(HttpStatus.BAD_REQUEST, "예정 배정이 발주 잔량을 넘습니다"),
    ALLOCATION_STATE_INVALID(HttpStatus.BAD_REQUEST, "활성 배정만 바꾸거나 옮기거나 해제할 수 있습니다"),
    EQUIPMENT_ALREADY_ALLOCATED(HttpStatus.BAD_REQUEST, "이미 배정된 장비입니다"),
    EQUIPMENT_STATE_INVALID(HttpStatus.BAD_REQUEST, "장비 상태가 맞지 않아 처리할 수 없습니다"),
    EQUIPMENT_DATE_ORDER(HttpStatus.BAD_REQUEST, "장비의 마지막 처리일보다 앞선 날짜입니다"),
    WARRANTY_DATE_ORDER(HttpStatus.BAD_REQUEST, "보증 만료일이 시작일보다 앞섭니다"),
    SERIAL_DUPLICATE(HttpStatus.BAD_REQUEST, "이미 등록된 시리얼입니다"),
    SERIAL_COUNT_MISMATCH(HttpStatus.BAD_REQUEST, "수량과 장비 수가 다릅니다"),
    INSPECTION_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "검수 대기 → 정상·불량, 정상 → 불량으로만 판정할 수 있습니다"),
    PRODUCT_INACTIVE(HttpStatus.BAD_REQUEST, "사용 중지된 제품입니다"),
    LOCATION_INACTIVE(HttpStatus.BAD_REQUEST, "사용 중지된 위치입니다"),
    OPENING_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "초기 재고를 넣을 수 없습니다"),
    CUTOVER_LOCKED(HttpStatus.BAD_REQUEST, "초기 재고·기준일 이전 납품 장비가 있거나 마감된 달이 있어 기준일을 바꿀 수 없습니다"),
    DOCUMENT_NO_DUPLICATE(HttpStatus.BAD_REQUEST, "같은 문서번호가 이미 있습니다"),
    PROJECT_STOCK_PROTECTED(HttpStatus.BAD_REQUEST, "스탁 프로젝트는 상태를 바꾸거나 지울 수 없습니다"),
    PROJECT_STATUS_BLOCKED(HttpStatus.BAD_REQUEST, "문서 상태 때문에 프로젝트 상태를 바꿀 수 없습니다"),
    PROJECT_HAS_DOCUMENTS(HttpStatus.BAD_REQUEST, "거래 문서가 있는 프로젝트는 삭제할 수 없습니다"),
    TRADE_DOCUMENT_STATE_INVALID(HttpStatus.BAD_REQUEST, "문서 상태에 맞지 않아 처리할 수 없습니다"),
    TRADE_LINE_REDUCE_BLOCKED(HttpStatus.BAD_REQUEST, "처리·배정된 수량보다 적게 줄일 수 없습니다"),
    TRADE_DOCUMENT_HAS_PROCESSING(HttpStatus.BAD_REQUEST, "처리된 것이 있는 문서는 취소하거나 거래처·프로젝트를 바꿀 수 없습니다"),
    RECEIPT_EXCEEDS_REMAINING(HttpStatus.BAD_REQUEST, "발주 잔량보다 많이 입고할 수 없습니다"),
    DELIVERY_EXCEEDS_REMAINING(HttpStatus.BAD_REQUEST, "매출 잔량보다 많이 납품할 수 없습니다"),
    RETURN_EXCEEDS_DELIVERED(HttpStatus.BAD_REQUEST, "납품·입고한 수량보다 많이 반품할 수 없습니다"),
    TRADE_LINE_MISMATCH(HttpStatus.BAD_REQUEST, "문서 품목과 맞지 않습니다"),
    REVERSAL_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "취소할 수 없는 처리입니다"),
    TRADE_LINE_CLOSED(HttpStatus.BAD_REQUEST, "마감된 품목이나 완료·취소된 문서에는 처리를 연결할 수 없습니다"),
    BUNDLE_CODE_DUPLICATE(HttpStatus.BAD_REQUEST, "이미 있는 묶음 코드입니다"),
    BUNDLE_COMPONENT_DUPLICATE(HttpStatus.BAD_REQUEST, "한 묶음에 같은 구성품을 두 줄로 넣을 수 없습니다"),
    BUNDLE_HAS_HISTORY(HttpStatus.BAD_REQUEST, "납품에 쓴 묶음은 삭제할 수 없습니다. 사용 중지해 주세요"),
    TRADE_LINE_DUPLICATE_PRODUCT(HttpStatus.BAD_REQUEST, "복사할 문서에 같은 제품의 품목이 이미 있습니다. 그 품목의 수량을 고쳐 주세요"),
    LOAN_STATE_INVALID(HttpStatus.BAD_REQUEST, "대차 문서 상태에 맞지 않아 처리할 수 없습니다"),
    LOAN_HAS_HISTORY(HttpStatus.BAD_REQUEST, "받거나 내보내거나 정산한 대차 문서는 삭제할 수 없습니다"),
    LOAN_EXCEEDS_REMAINING(HttpStatus.BAD_REQUEST, "대차 품목의 남은 수량을 넘습니다"),
    LOAN_NO_PERMANENT_DELIVERY(HttpStatus.BAD_REQUEST, "원물 반환 방식으로 빌린 장비는 납품할 수 없습니다. 임시 설치만 할 수 있습니다"),
    REVIEW_ALREADY_DECIDED(HttpStatus.BAD_REQUEST, "이미 처리된 승인·확인 요청입니다"),
    REVIEW_KIND_MISMATCH(HttpStatus.BAD_REQUEST, "승인 요청은 승인·반려로, 확인 요청은 확인으로 처리합니다"),
    FILE_EMPTY(HttpStatus.BAD_REQUEST, "빈 파일은 올릴 수 없습니다"),
    FILE_TOO_LARGE(HttpStatus.BAD_REQUEST, "파일은 20MB까지 올릴 수 있습니다"),
    FILE_TYPE_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "PDF·JPG·PNG 파일만 올릴 수 있습니다"),
    EXPORT_TOO_LARGE(HttpStatus.BAD_REQUEST, "내보낼 줄이 너무 많습니다. 조건을 좁혀 주세요 (최대 50,000줄)"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버 오류가 발생했습니다");

    private final HttpStatus status;
    private final String defaultMessage;

    ErrorCode(HttpStatus status, String defaultMessage) {
        this.status = status;
        this.defaultMessage = defaultMessage;
    }

    public HttpStatus status() {
        return status;
    }

    public String defaultMessage() {
        return defaultMessage;
    }
}
