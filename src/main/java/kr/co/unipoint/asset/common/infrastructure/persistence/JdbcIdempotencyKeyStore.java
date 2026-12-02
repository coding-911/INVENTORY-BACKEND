package kr.co.unipoint.asset.common.infrastructure.persistence;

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
    public boolean claim(UUID key, UUID userId, String action, String requestHash) {
        Integer inserted = separateTx.execute(status -> jdbc.sql("""
                        INSERT INTO common.idempotency_keys (idempotency_key, user_id, action, request_hash)
                        VALUES (:key, :userId, :action, :requestHash)
                        ON CONFLICT (idempotency_key) DO NOTHING
                        """)
                .param("key", key.toString())
                .param("userId", userId)
                .param("action", action)
                .param("requestHash", requestHash)
                .update());
        boolean claimed = inserted != null && inserted == 1;
        if (claimed) {
            markClaimedInCurrentRequest(key);
        }
        return claimed;
    }

    @Override
    public Optional<StoredKey> find(UUID key) {
        return jdbc.sql("""
                        SELECT user_id, action, request_hash, status, response_status, response_body::text AS response_body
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
                        rs.getString("response_body")))
                .optional();
    }

    @Override
    public void complete(UUID key, ResponseEntity<?> response) {
        jdbc.sql("""
                        UPDATE common.idempotency_keys
                        SET status = 'DONE', response_status = :status, response_body = CAST(:body AS json), completed_at = now()
                        WHERE idempotency_key = :key
                        """)
                .param("key", key.toString())
                .param("status", response.getStatusCode().value())
                .param("body", json.writeValueAsString(response.getBody()))
                .update();
    }

    @Override
    public void recordFailure(ResponseEntity<?> response) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return;
        }
        UUID key = (UUID) attributes.getAttribute(CLAIMED_KEY, RequestAttributes.SCOPE_REQUEST);
        if (key == null) {
            return;
        }
        attributes.removeAttribute(CLAIMED_KEY, RequestAttributes.SCOPE_REQUEST);
        if (response.getStatusCode().is4xxClientError()) {
            separateTx.executeWithoutResult(status -> complete(key, response));
        } else {
            separateTx.executeWithoutResult(
                    status -> jdbc.sql("DELETE FROM common.idempotency_keys WHERE idempotency_key = :key")
                            .param("key", key.toString())
                            .update());
        }
    }

    @Override
    public int deleteExpired() {
        return jdbc.sql("DELETE FROM common.idempotency_keys WHERE created_at < now() - interval '7 days'")
                .update();
    }

    private static void markClaimedInCurrentRequest(UUID key) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            attributes.setAttribute(CLAIMED_KEY, key, RequestAttributes.SCOPE_REQUEST);
        }
    }
}
