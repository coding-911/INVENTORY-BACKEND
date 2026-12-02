package kr.co.unipoint.asset.cost.infrastructure.persistence;

import jakarta.persistence.EntityManager;
import kr.co.unipoint.asset.cost.domain.Currency;

/**
 * 새 통화를 {@code persist}로 넣는다. Spring Data의 {@code save}는 id가 있으면 기존 행을 찾아 고치므로(merge), 그사이 다른 요청이 같은 코드를
 * 넣었으면 그 행을 덮어쓴다. {@code persist}는 기본 키 위반으로 실패한다.
 */
class CurrencyInsertsImpl implements CurrencyInserts {

    private final EntityManager entityManager;

    CurrencyInsertsImpl(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public void insert(Currency currency) {
        entityManager.persist(currency);
        entityManager.flush();
    }
}
