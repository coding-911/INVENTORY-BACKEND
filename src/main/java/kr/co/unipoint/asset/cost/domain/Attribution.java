package kr.co.unipoint.asset.cost.domain;

import java.time.LocalDate;
import kr.co.unipoint.asset.common.api.BusinessException;

/** 금액 귀속일 입력 검사 (#103, INV-85). */
public final class Attribution {

    private Attribution() {}

    /**
     * 직접 입력이면 귀속일이 있어야 하고, 아니면 없어야 한다. 어기면 400 {@code VALIDATION_FAILED}.
     *
     * @param field 오류의 필드 이름 앞부분(예: {@code lines[0].})
     */
    public static void check(boolean manual, LocalDate attributionDate, String field) {
        if (manual && attributionDate == null) {
            throw BusinessException.invalidField(field + "attributionDate", "REQUIRED", "직접 정하면 귀속일을 넣어 주세요");
        }
        if (!manual && attributionDate != null) {
            throw BusinessException.invalidField(
                    field + "attributionDate", "NOT_ALLOWED", "귀속일은 귀속 기준이 직접(MANUAL)일 때만 넣습니다");
        }
    }
}
