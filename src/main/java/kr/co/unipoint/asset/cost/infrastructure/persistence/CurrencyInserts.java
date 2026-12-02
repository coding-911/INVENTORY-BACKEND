package kr.co.unipoint.asset.cost.infrastructure.persistence;

import kr.co.unipoint.asset.cost.domain.Currency;

/** Spring Data에 직접 만든 메서드를 붙이는 조각(fragment). 구현은 {@link CurrencyInsertsImpl}. */
interface CurrencyInserts {

    void insert(Currency currency);
}
