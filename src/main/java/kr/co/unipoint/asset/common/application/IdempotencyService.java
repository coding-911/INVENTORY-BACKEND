package kr.co.unipoint.asset.common.application;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.Optional;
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
        Optional<OffsetDateTime> claimedAt = store.claim(key, userId, action, requestHash);
        if (claimedAt.isEmpty()) {
            return replay(key, userId, action, requestHash, work);
        }
        return process(key, claimedAt.get(), work);
    }

    private ResponseEntity<?> process(UUID key, OffsetDateTime claimedAt, Supplier<? extends ResponseEntity<?>> work) {
        return tx.execute(status -> {
            store.lock(key); // 처리하는 동안 잠가, 살아 있는 요청의 키를 버려진 것으로 보지 않게 한다
            ResponseEntity<?> response = work.get();
            // 잠그기 전에 다른 요청이 키를 넘겨받았으면 그 요청이 처리하므로 이 처리는 되돌린다
            if (!store.complete(key, claimedAt, response)) {
                throw new BusinessException(ErrorCode.REQUEST_IN_PROGRESS);
            }
            return response;
        });
    }

    private ResponseEntity<?> replay(
            UUID key, UUID userId, String action, String requestHash, Supplier<? extends ResponseEntity<?>> work) {
        // 찾지 못하면 그사이 서버 오류로 키가 지워진 것이다. 처리 중으로 알리고 다시 보내게 한다
        StoredKey stored = store.find(key).orElseThrow(() -> new BusinessException(ErrorCode.REQUEST_IN_PROGRESS));
        if (!stored.userId().equals(userId)) {
            throw new BusinessException(ErrorCode.REQUEST_KEY_REUSED);
        }
        boolean same = stored.action().equals(action) && stored.requestHash().equals(requestHash);
        if (!stored.done()) {
            // 처리 중이면 내용이 달라도 409다. 400을 받고 바로 확인하면 아직 끝나지 않은 처리가 보이지 않아 또 보내게 된다
            if (!store.abandoned(key)) {
                throw new BusinessException(ErrorCode.REQUEST_IN_PROGRESS);
            }
            if (!same) {
                throw new BusinessException(ErrorCode.REQUEST_KEY_REUSED);
            }
            // 처리 중에 서버가 멈춰 남은 키다. 그 처리는 되돌려졌으니 같은 요청이면 넘겨받아 다시 처리한다
            OffsetDateTime takenAt = store.takeOver(key, stored.claimedAt())
                    .orElseThrow(() -> new BusinessException(ErrorCode.REQUEST_IN_PROGRESS));
            return process(key, takenAt, work);
        }
        if (!same) {
            throw new BusinessException(ErrorCode.REQUEST_KEY_REUSED);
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
