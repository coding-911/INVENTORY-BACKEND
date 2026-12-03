package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import kr.co.unipoint.asset.inventory.application.Refs.UserRef;

/**
 * 기준일 (응답 객체 {@code Cutover}, API 명세서 3절).
 *
 * @param cutoverDate 아직 정하지 않았으면 null
 * @param locked 초기 재고·기준일 이전 납품 장비가 있거나 마감된 달이 있어 바꿀 수 없는지(INV-58)
 * @param setBy 정한 적이 없으면 null
 */
public record CutoverView(LocalDate cutoverDate, boolean locked, UserRef setBy, OffsetDateTime setAt, int version) {

    CutoverView withLocked(boolean value) {
        return new CutoverView(cutoverDate, value, setBy, setAt, version);
    }
}
