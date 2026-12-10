package kr.co.unipoint.asset.cost.domain;

import java.util.Optional;
import java.util.UUID;

/** 부대비용 저장소. 구현은 {@code infrastructure/persistence}. */
public interface ExtraCosts {

    /** 삭제되지 않은 부대비용을 쓰기 잠금(FOR UPDATE)해 읽는다. */
    Optional<ExtraCost> lock(UUID id);

    /** 새 id로 넣고 id를 돌려준다. */
    UUID insert(ExtraCost cost, UUID actorId);

    /** version이 맞을 때만 고친다. 고쳤으면 true. */
    boolean update(ExtraCost cost, UUID actorId);

    /** version이 맞을 때만 소프트 삭제한다. 지웠으면 true. */
    boolean delete(UUID id, int version, UUID actorId);

    /**
     * 대차 문서를 공유 잠금(FOR SHARE)해 방향을 준다. 없거나 삭제됐으면 빈 값.
     *
     * @return {@code IN}·{@code OUT}
     */
    Optional<String> lockLoanDirection(UUID loanDocumentId);
}
