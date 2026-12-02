package kr.co.unipoint.asset.common.application;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import java.util.function.Supplier;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.common.api.IdempotencyExecutor;
import kr.co.unipoint.asset.common.application.IdempotencyKeyStore.StoredKey;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** {@link IdempotencyExecutor} 구현. 처리 순서는 그 인터페이스 설명을 본다. */
@Service
class IdempotencyService implements IdempotencyExecutor {

    private final IdempotencyKeyStore store;
    private final JsonMapper json;
    private final TransactionTemplate tx;

    IdempotencyService(IdempotencyKeyStore store, JsonMapper json, PlatformTransactionManager transactionManager) {
        this.store = store;
        this.json = json;
        this.tx = new TransactionTemplate(transactionManager);
    }

    @Override
    public ResponseEntity<?> execute(
            UUID key, UUID userId, String action, Object request, Supplier<? extends ResponseEntity<?>> work) {
        if (key == null) {
            return work.get();
        }
        String requestHash = hash(request);
        if (!store.claim(key, userId, action, requestHash)) {
            return replay(key, userId, action, requestHash);
        }
        return tx.execute(status -> {
            ResponseEntity<?> response = work.get();
            store.complete(key, response);
            return response;
        });
    }

    private ResponseEntity<?> replay(UUID key, UUID userId, String action, String requestHash) {
        // 찾지 못하면 그사이 서버 오류로 키가 지워진 것이다. 처리 중으로 알리고 다시 보내게 한다
        StoredKey stored = store.find(key).orElseThrow(() -> new BusinessException(ErrorCode.REQUEST_IN_PROGRESS));
        if (!stored.userId().equals(userId)
                || !stored.action().equals(action)
                || !stored.requestHash().equals(requestHash)) {
            throw new BusinessException(ErrorCode.REQUEST_KEY_REUSED);
        }
        if (!stored.done()) {
            throw new BusinessException(ErrorCode.REQUEST_IN_PROGRESS);
        }
        return ResponseEntity.status(stored.responseStatus())
                .contentType(MediaType.APPLICATION_JSON)
                .body(json.readTree(stored.responseBody()));
    }

    private String hash(Object request) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(request));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256을 쓸 수 없습니다", e);
        }
    }
}
