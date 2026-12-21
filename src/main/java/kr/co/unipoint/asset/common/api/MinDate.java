package kr.co.unipoint.asset.common.api;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.time.LocalDate;

/**
 * 요청에 넣는 날짜의 하한 {@link #FLOOR}(API 명세서 1.9). {@code 0206-10-30} 같은 연도 오타가 저장되지 않게 한다. null은 통과한다(필수는
 * {@code @NotNull}이 본다). 어기면 400 {@code VALIDATION_FAILED}, 필드 코드 {@code MIN_DATE}.
 */
@Documented
@Constraint(validatedBy = MinDate.Validator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT, ElementType.TYPE_USE})
@Retention(RetentionPolicy.RUNTIME)
public @interface MinDate {

    LocalDate FLOOR = LocalDate.of(2000, 1, 1);

    String message() default "2000-01-01부터 넣을 수 있습니다";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<MinDate, LocalDate> {
        @Override
        public boolean isValid(LocalDate value, ConstraintValidatorContext context) {
            return value == null || !value.isBefore(FLOOR);
        }
    }
}
