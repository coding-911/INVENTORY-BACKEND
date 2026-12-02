package kr.co.unipoint.asset.cost.application;

import java.util.List;
import java.util.Optional;

/** 통화 화면 조회. 구현은 {@code infrastructure/persistence}. */
public interface CurrencyQueries {

    /** 코드 순. {@code active}가 null이면 켜진 것과 꺼진 것 모두. */
    List<CurrencyView> findAll(Boolean active);

    Optional<CurrencyView> findByCode(String code);
}
