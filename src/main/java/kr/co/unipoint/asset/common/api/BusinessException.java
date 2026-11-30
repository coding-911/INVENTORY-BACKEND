package kr.co.unipoint.asset.common.api;

import java.util.List;
import kr.co.unipoint.asset.common.api.ErrorDetail.FieldViolation;

/**
 * 업무 규칙 위반. 공통 예외 처리기가 {@link ErrorCode}의 HTTP 상태로 응답을 만든다 (docs/dev/conventions.md 7절).
 */
public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;
    private final String invariant;
    private final Object details;
    private final List<FieldViolation> violations;

    public BusinessException(ErrorCode errorCode) {
        this(errorCode, null, null, null);
    }

    public BusinessException(ErrorCode errorCode, Object details) {
        this(errorCode, null, null, details);
    }

    /**
     * @param message 사용자에게 보일 메시지. null이면 오류 코드의 기본 메시지
     * @param invariant 위반한 불변 조건 번호(예: {@code INV-03}). 없으면 null
     * @param details 오류 상세의 {@code details}. 없으면 null
     */
    public BusinessException(ErrorCode errorCode, String message, String invariant, Object details) {
        super(message != null ? message : errorCode.defaultMessage());
        this.errorCode = errorCode;
        this.invariant = invariant;
        this.details = details;
        this.violations = List.of();
    }

    private BusinessException(FieldViolation violation) {
        super(ErrorCode.VALIDATION_FAILED.defaultMessage());
        this.errorCode = ErrorCode.VALIDATION_FAILED;
        this.invariant = null;
        this.details = null;
        this.violations = List.of(violation);
    }

    /**
     * Bean Validation으로 검사할 수 없는 입력 오류. 예: 그 API가 허용하지 않는 정렬 항목. 400 {@code VALIDATION_FAILED}의
     * {@code errors}에 한 건이 들어간다.
     */
    public static BusinessException invalidField(String field, String code, String message) {
        return new BusinessException(new FieldViolation(field, code, message));
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

    public String invariant() {
        return invariant;
    }

    public Object details() {
        return details;
    }

    public List<FieldViolation> violations() {
        return violations;
    }
}
