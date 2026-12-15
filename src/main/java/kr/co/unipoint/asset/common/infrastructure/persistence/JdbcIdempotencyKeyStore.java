package kr.co.unipoint.asset.common.infrastructure.persistence;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.common.application.IdempotencyKeyStore;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import tools.jackson.databind.json.JsonMapper;

/** {@link IdempotencyKeyStore}의 JdbcClient 구현. 업무 트랜잭션과 따로 커밋하는 쓰기는 {@code REQUIRES_NEW}로 한다. */
@Component
class JdbcIdempotencyKeyStore implements IdempotencyKeyStore {

    private static final String CLAIMED_KEY = JdbcIdempotencyKeyStore.class.getName() + ".claimedKey";

    /** 키 권고 잠금의 첫 키. 다른 권고 잠금과 겹치지 않게 모듈마다 정한 값을 쓴다. 둘째 키는 키의 해시라, 겹치면 처리 중으로 더 보수적으로 볼 뿐이다. */
    private static final int LOCK_CLASS = 7303;

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final TransactionTemplate separateTx;

    JdbcIdempotencyKeyStore(JdbcClient jdbc, JsonMapper json, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.json = json;
        this.separateTx = new TransactionTemplate(transactionManager);
        this.separateTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    public Optional<OffsetDateTime> claim(UUID key, UUID userId, String action, String requestHash) {
        Optional<OffsetDateTime> claimedAt = separateTx.execute(status -> jdbc.sql("""
                        INSERT INTO common.idempotency_keys (idempotency_key, user_id, action, request_hash)
                        VALUES (:key, :userId, :action, :requestHash)
                        ON CONFLICT (idempotency_key) DO NOTHING
                        RETURNING created_at
                        """)
                .param("key", key.toString())
                .param("userId", userId)
                .param("action", action)
                .param("requestHash", requestHash)
                .query(OffsetDateTime.class)
                .optional());
        claimedAt.ifPresent(at -> markClaimedInCurrentRequest(key, at));
        return claimedAt;
    }

    @Override
    public Optional<StoredKey> find(UUID key) {
        return jdbc.sql("""
                        SELECT user_id, action, request_hash, status, response_status, response_body::text AS response_body,
                               created_at
                        FROM common.idempotency_keys
                        WHERE idempotency_key = :key
                        """)
                .param("key", key.toString())
                .query((rs, rowNum) -> new StoredKey(
                        rs.getObject("user_id", UUID.class),
                        rs.getString("action"),
                        rs.getString("request_hash"),
                        rs.getString("status"),
                        (Integer) rs.getObject("response_status"),
                        rs.getString("response_body"),
                        rs.getObject("created_at", OffsetDateTime.class)))
                .optional();
    }

    @Override
    public void lock(UUID key) {
        jdbc.sql("SELECT pg_advisory_xact_lock(:cls, :hash)")
                .param("cls", LOCK_CLASS)
                .param("hash", key.hashCode())
                .query()
                .listOfRows();
    }

    @Override
    public boolean abandoned(UUID key) {
        // 2분은 키를 저장한 뒤 업무 트랜잭션이 키를 잠그기까지의 틈(DB 연결 대기, Hikari 기본 최대 30초)보다 길어야 한다.
        // 짧으면 아직 잠그기 전인 살아 있는 요청을 버려진 것으로 본다. 잠금은 따로 연 짧은 트랜잭션에서 잡아 보고 바로 푼다
        Boolean abandoned = separateTx.execute(status -> jdbc.sql("""
                        SELECT CASE WHEN created_at < now() - interval '2 minutes'
                                    THEN pg_try_advisory_xact_lock(:cls, :hash) ELSE false END
                        FROM common.idempotency_keys
                        WHERE idempotency_key = :key AND status = 'IN_PROGRESS'
                        """)
                .param("cls", LOCK_CLASS)
                .param("hash", key.hashCode())
                .param("key", key.toString())
                .query(Boolean.class)
                .optional()
                .orElse(false));
        return Boolean.TRUE.equals(abandoned);
    }

    @Override
    public Optional<OffsetDateTime> takeOver(UUID key, OffsetDateTime claimedAt) {
        Optional<OffsetDateTime> takenAt = separateTx.execute(status -> jdbc.sql("""
                        UPDATE common.idempotency_keys SET created_at = now()
                        WHERE idempotency_key = :key AND status = 'IN_PROGRESS' AND created_at = :claimedAt
                        RETURNING created_at
                        """)
                .param("key", key.toString())
                .param("claimedAt", claimedAt)
                .query(OffsetDateTime.class)
                .optional());
        takenAt.ifPresent(at -> markClaimedInCurrentRequest(key, at));
        return takenAt;
    }

    @Override
    public boolean complete(UUID key, OffsetDateTime claimedAt, ResponseEntity<?> response) {
        return jdbc.sql("""
                        UPDATE common.idempotency_keys
                        SET status = 'DONE', response_status = :status, response_body = CAST(:body AS json), completed_at = now()
                        WHERE idempotency_key = :key AND status = 'IN_PROGRESS' AND created_at = :claimedAt
                        """)
                        .param("key", key.toString())
                        .param("claimedAt", claimedAt)
                        .param("status", response.getStatusCode().value())
                        .param("body", json.writeValueAsString(response.getBody()))
                        .update()
                == 1;
    }

    @Override
    public void recordFailure(ResponseEntity<?> response) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return;
        }
        Claim claim = (Claim) attributes.getAttribute(CLAIMED_KEY, RequestAttributes.SCOPE_REQUEST);
        if (claim == null) {
            return;
        }
        attributes.removeAttribute(CLAIMED_KEY, RequestAttributes.SCOPE_REQUEST);
        // 아직 처리 중이고 저장 시각이 그대로일 때만 정리한다. 이미 끝났으면(응답을 쓰다 실패) 그 결과를 지키고, 다른 요청이 넘겨받았으면 그 요청의 키다
        if (response.getStatusCode().is4xxClientError()) {
            separateTx.executeWithoutResult(status -> jdbc.sql("""
                            UPDATE common.idempotency_keys
                            SET status = 'DONE', response_status = :status, response_body = CAST(:body AS json),
                                completed_at = now()
                            WHERE idempotency_key = :key AND status = 'IN_PROGRESS' AND created_at = :claimedAt
                            """)
                    .param("key", claim.key().toString())
                    .param("claimedAt", claim.at())
                    .param("status", response.getStatusCode().value())
                    .param("body", json.writeValueAsString(response.getBody()))
                    .update());
        } else {
            separateTx.executeWithoutResult(status -> jdbc.sql("""
                            DELETE FROM common.idempotency_keys
                            WHERE idempotency_key = :key AND status = 'IN_PROGRESS' AND created_at = :claimedAt
                            """)
                    .param("key", claim.key().toString())
                    .param("claimedAt", claim.at())
                    .update());
        }
    }

    @Override
    public int deleteExpired() {
        return jdbc.sql("DELETE FROM common.idempotency_keys WHERE created_at < now() - interval '7 days'")
                .update();
    }

    private static void markClaimedInCurrentRequest(UUID key, OffsetDateTime at) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            attributes.setAttribute(CLAIMED_KEY, new Claim(key, at), RequestAttributes.SCOPE_REQUEST);
        }
    }

    /** 이번 요청이 저장(넘겨받은) 키와 그 시각. */
    private record Claim(UUID key, OffsetDateTime at) {}
}
