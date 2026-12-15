package kr.co.unipoint.asset.common.application;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.ResponseEntity;

/**
 * 중복 요청 키 저장 ({@code common.idempotency_keys}, docs/db/table-definition.md 5.12, docs/api/api-spec.md 1.5). 구현은
 * {@code infrastructure/persistence}.
 *
 * <p>키를 처음 저장·넘겨받을 때와 오류 응답을 저장·키를 지울 때는 업무 트랜잭션과 따로 커밋한다. 처리 중인 키가 다른 요청에 보여야 하고, 업무가 되돌려져도
 * 오류 응답은 남아야 하기 때문이다.
 */
public interface IdempotencyKeyStore {

    /** 키를 IN_PROGRESS로 저장하고 저장 시각을 준다. 이미 있으면 저장하지 않고 빈 값. */
    Optional<OffsetDateTime> claim(UUID key, UUID userId, String action, String requestHash);

    Optional<StoredKey> find(UUID key);

    /** 키를 잠근다. 업무 처리와 같은 트랜잭션에서 처리 전에 부르고, 트랜잭션이 끝나면 풀린다. 잠겨 있으면 그 키의 요청이 아직 처리 중이다. */
    void lock(UUID key);

    /** IN_PROGRESS 키가 버려졌는지 본다. 저장한 지 2분이 지났고 잠근 요청이 없으면 처리 중에 서버가 멈춰 남은 것이다. */
    boolean abandoned(UUID key);

    /**
     * 버려진 키를 이번 요청이 넘겨받고 새 저장 시각을 준다. 그 시각이 {@code claimedAt} 그대로일 때만 바꾸므로 동시에 와도 하나만 받는다(나머지는 빈 값).
     * 넘겨받은 키는 처음 저장한 키처럼 오류 응답에 맞춰 정리된다.
     */
    Optional<OffsetDateTime> takeOver(UUID key, OffsetDateTime claimedAt);

    /**
     * 성공 응답을 저장하고 DONE으로 바꾼다. 업무 처리와 같은 트랜잭션에서 부른다. 키가 아직 IN_PROGRESS이고 저장 시각이 {@code claimedAt} 그대로일 때만
     * 바꾸고, 그사이 다른 요청이 넘겨받았으면 바꾸지 않고 false.
     */
    boolean complete(UUID key, OffsetDateTime claimedAt, ResponseEntity<?> response);

    /**
     * 이번 요청에서 저장한 키가 있으면 오류 응답에 맞춰 정리한다. 업무 오류(4xx)면 응답을 저장하고, 서버 오류(5xx)면 키를 지워 같은 키로 다시 보낼 수 있게
     * 한다. 키가 아직 IN_PROGRESS이고 저장 시각이 그대로일 때만 정리하므로, 이미 끝난 키(응답을 쓰다 실패한 경우)나 다른 요청이 넘겨받은 키는 건드리지 않는다.
     * 공통 예외 처리기가 부른다.
     */
    void recordFailure(ResponseEntity<?> response);

    /** 7일이 지난 키를 지운다 (docs/api/api-spec.md 1.5). */
    int deleteExpired();

    /** 저장된 키 한 줄. {@code status}는 IN_PROGRESS 또는 DONE. {@code claimedAt}은 저장(넘겨받은) 시각. */
    record StoredKey(
            UUID userId,
            String action,
            String requestHash,
            String status,
            Integer responseStatus,
            String responseBody,
            OffsetDateTime claimedAt) {

        public boolean done() {
            return "DONE".equals(status);
        }
    }
}
