package kr.co.unipoint.asset.cost.infrastructure.persistence;

import kr.co.unipoint.asset.cost.domain.Currency;
import kr.co.unipoint.asset.cost.domain.CurrencyRepository;
import org.springframework.data.jpa.repository.JpaRepository;

/** {@link CurrencyRepository}의 Spring Data 구현. {@code insert}는 {@link CurrencyInsertsImpl}이 한다. */
interface JpaCurrencyRepository extends JpaRepository<Currency, String>, CurrencyRepository, CurrencyInserts {}
