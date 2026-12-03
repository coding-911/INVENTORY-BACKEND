package kr.co.unipoint.asset.project.domain;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/** 문서 변경 이력 저장소. 구현은 {@code infrastructure/persistence}. */
public interface TradeDocumentChangeRepository {

    <S extends TradeDocumentChange> Iterable<S> saveAll(Iterable<S> changes);

    /** 주어진 품목 중 변경 이력이 있는 것. 이력이 있는 줄은 뺄 수 없다. */
    Set<UUID> linesWithHistory(Collection<UUID> lineIds);
}
