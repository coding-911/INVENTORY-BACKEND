package kr.co.unipoint.asset.cost.domain;

import java.util.Optional;

/** 통화 저장소. 구현은 {@code infrastructure/persistence}. */
public interface CurrencyRepository {

    boolean existsById(String code);

    Optional<Currency> findById(String code);

    /**
     * 새 통화를 넣고 바로 DB에 반영한다. 같은 코드가 이미 있으면 기존 행을 덮어쓰지 않고 기본 키 위반으로 실패한다. id(코드)를 앱이 정하는 엔티티는 일반 저장이
     * 기존 행을 찾아 고치는 방식(merge)으로 동작해서 따로 둔다.
     */
    void insert(Currency currency);

    /** 고친 내용을 바로 DB에 반영한다. 같은 트랜잭션에서 조회 SQL로 다시 읽기 전에 부른다. */
    Currency saveAndFlush(Currency currency);
}
