package kr.co.unipoint.asset.common.application;

import java.util.Optional;
import java.util.UUID;
import org.springframework.http.ResponseEntity;

/**
 * 중복 요청 키 저장 ({@code common.idempotency_keys}, docs/db/table-definition.md 5.13, docs/api/api-spec.md 1.5). 구현은
 * {@code infrastructure/persistence}.
 *
 * <p>키를 처음 저장할 때와 오류 응답을 저장·키를 지울 때는 업무 트랜잭션과 따로 커밋한다. 처리 중인 키가 다른 요청에 보여야 하고, 업무가 되돌려져도 오류
 * 응답은 남아야 하기 때문이다.
 */
public interface IdempotencyKeyStore {

    /** 키를 IN_PROGRESS로 저장한다. 이미 있으면 저장하지 않고 false. */
    boolean claim(UUID key, UUID userId, String action, String requestHash);

    Optional<StoredKey> find(UUID key);

    /** 성공 응답을 저장하고 DONE으로 바꾼다. 업무 처리와 같은 트랜잭션에서 부른다. */
    void complete(UUID key, ResponseEntity<?> response);

    /**
     * 이번 요청에서 저장한 키가 있으면 오류 응답에 맞춰 정리한다. 업무 오류(4xx)면 응답을 저장하고, 서버 오류(5xx)면 키를 지워 같은 키로 다시 보낼 수 있게
     * 한다. 공통 예외 처리기가 부른다.
     */
    void recordFailure(ResponseEntity<?> response);

    /** 7일이 지난 키를 지운다 (docs/api/api-spec.md 1.5). */
    int deleteExpired();

    /** 저장된 키 한 줄. {@code status}는 IN_PROGRESS 또는 DONE. */
    record StoredKey(
            UUID userId,
            String action,
            String requestHash,
            String status,
            Integer responseStatus,
            String responseBody) {

        public boolean done() {
            return "DONE".equals(status);
        }
    }
}
