package kr.co.unipoint.asset.loan.domain;

import java.util.List;

/** 대차 문서 변경 이력 저장소. 구현은 {@code infrastructure/persistence}. */
public interface LoanDocumentChangeRepository {

    /** 화면 조회(JdbcClient)가 바로 읽도록 flush한다. */
    <S extends LoanDocumentChange> List<S> saveAllAndFlush(Iterable<S> changes);
}
