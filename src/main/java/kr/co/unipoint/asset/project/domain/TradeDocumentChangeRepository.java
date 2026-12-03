package kr.co.unipoint.asset.project.domain;

/** 문서 변경 이력 저장소. 구현은 {@code infrastructure/persistence}. */
public interface TradeDocumentChangeRepository {

    <S extends TradeDocumentChange> Iterable<S> saveAll(Iterable<S> changes);
}
