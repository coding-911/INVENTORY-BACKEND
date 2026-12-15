package kr.co.unipoint.asset.common.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import kr.co.unipoint.asset.common.application.IdempotencyKeyStore;
import kr.co.unipoint.asset.support.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdempotencyExecutorTest.ProbeController.class})
class IdempotencyExecutorTest {

    static final AtomicInteger calls = new AtomicInteger();
    static volatile CountDownLatch started = new CountDownLatch(1);
    static volatile CountDownLatch release = new CountDownLatch(0);

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    IdempotencyKeyStore store;

    @Autowired
    PlatformTransactionManager transactionManager;

    final UUID user = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        calls.set(0);
        jdbc.sql("CREATE TABLE IF NOT EXISTS public.probe_writes (id uuid PRIMARY KEY)")
                .update();
        jdbc.sql("TRUNCATE public.probe_writes").update();
    }

    @Test
    void INV08_같은_키로_다시_보내면_처음_응답을_그대로_돌려주고_한_번만_처리한다() throws Exception {
        UUID key = UUID.randomUUID();

        MvcTestResult first = post("/probe/write/ok", key, user, "{\"quantity\":3}");
        MvcTestResult second = post("/probe/write/ok", key, user, "{\"quantity\":3}");

        assertThat(first).hasStatus(HttpStatus.CREATED);
        assertThat(second).hasStatus(HttpStatus.CREATED);
        assertThat(second.getResponse().getContentAsString())
                .isEqualTo(first.getResponse().getContentAsString()); // 필드 순서까지 같다
        assertThat(calls).hasValue(1);
        assertThat(writes()).isEqualTo(1);
        assertThat(row(key)).containsEntry("status", "DONE").containsEntry("response_status", 201);
    }

    @Test
    void INV08_요청_내용이_다르면_REQUEST_KEY_REUSED() {
        UUID key = UUID.randomUUID();
        post("/probe/write/ok", key, user, "{\"quantity\":3}");

        MvcTestResult result = post("/probe/write/ok", key, user, "{\"quantity\":4}");

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("REQUEST_KEY_REUSED");
        assertThat(calls).hasValue(1);
    }

    @Test
    void INV08_요청자가_다르면_REQUEST_KEY_REUSED() {
        UUID key = UUID.randomUUID();
        post("/probe/write/ok", key, user, "{\"quantity\":3}");

        MvcTestResult result = post("/probe/write/ok", key, UUID.randomUUID(), "{\"quantity\":3}");

        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("REQUEST_KEY_REUSED");
    }

    @Test
    void INV08_동작이_다르면_REQUEST_KEY_REUSED() {
        UUID key = UUID.randomUUID();
        post("/probe/write/ok", key, user, "{\"quantity\":3}");

        MvcTestResult result = post("/probe/write/other", key, user, "{\"quantity\":3}");

        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("REQUEST_KEY_REUSED");
    }

    @Test
    void INV08_처리_중인_키는_409_REQUEST_IN_PROGRESS이고_한_번만_처리한다() throws Exception {
        UUID key = UUID.randomUUID();
        started = new CountDownLatch(1);
        release = new CountDownLatch(1);

        CompletableFuture<MvcTestResult> first =
                CompletableFuture.supplyAsync(() -> post("/probe/write/slow", key, user, "{\"quantity\":1}"));
        assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
        MvcTestResult second = post("/probe/write/slow", key, user, "{\"quantity\":1}");
        release.countDown();

        assertThat(second).hasStatus(HttpStatus.CONFLICT);
        assertThat(second).bodyJson().extractingPath("$.code").isEqualTo("REQUEST_IN_PROGRESS");
        assertThat(first.get(10, TimeUnit.SECONDS)).hasStatus(HttpStatus.CREATED);
        assertThat(calls).hasValue(1);
        assertThat(writes()).isEqualTo(1);
    }

    @Test
    void INV08_처리_중인_키는_내용이_달라도_409이고_한_번만_처리한다() throws Exception {
        UUID key = UUID.randomUUID();
        started = new CountDownLatch(1);
        release = new CountDownLatch(1);

        CompletableFuture<MvcTestResult> first =
                CompletableFuture.supplyAsync(() -> post("/probe/write/slow", key, user, "{\"quantity\":1}"));
        assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
        MvcTestResult second = post("/probe/write/slow", key, user, "{\"quantity\":2}");
        release.countDown();

        assertThat(second).hasStatus(HttpStatus.CONFLICT);
        assertThat(second).bodyJson().extractingPath("$.code").isEqualTo("REQUEST_IN_PROGRESS");
        assertThat(first.get(10, TimeUnit.SECONDS)).hasStatus(HttpStatus.CREATED);
        assertThat(calls).hasValue(1);
    }

    @Test
    void 처리_중에_멈춰_2분_넘게_남은_키는_같은_요청이면_다시_처리한다() {
        UUID key = UUID.randomUUID();
        post("/probe/write/ok", key, user, "{\"quantity\":3}");
        leaveInProgress(key, "3 minutes");

        MvcTestResult retry = post("/probe/write/ok", key, user, "{\"quantity\":3}");

        assertThat(retry).hasStatus(HttpStatus.CREATED);
        assertThat(calls).hasValue(2);
        assertThat(row(key)).containsEntry("status", "DONE").containsEntry("response_status", 201);
    }

    @Test
    void 처리_중에_멈춰_남은_키에_내용이_다르면_REQUEST_KEY_REUSED() {
        UUID key = UUID.randomUUID();
        post("/probe/write/ok", key, user, "{\"quantity\":3}");
        leaveInProgress(key, "3 minutes");

        MvcTestResult result = post("/probe/write/ok", key, user, "{\"quantity\":4}");

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("REQUEST_KEY_REUSED");
        assertThat(calls).hasValue(1);
    }

    @Test
    void 오래된_키라도_잠근_요청이_있으면_409() throws Exception {
        UUID key = UUID.randomUUID();
        post("/probe/write/ok", key, user, "{\"quantity\":3}");
        leaveInProgress(key, "3 minutes");
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch unlock = new CountDownLatch(1);
        CompletableFuture<Void> holder =
                CompletableFuture.runAsync(() -> new TransactionTemplate(transactionManager).executeWithoutResult(s -> {
                    store.lock(key);
                    locked.countDown();
                    ProbeController.await(unlock);
                }));
        assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

        MvcTestResult result;
        try {
            result = post("/probe/write/ok", key, user, "{\"quantity\":3}");
        } finally {
            unlock.countDown();
        }
        holder.get(10, TimeUnit.SECONDS);

        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("REQUEST_IN_PROGRESS");
        assertThat(calls).hasValue(1);
    }

    @Test
    void 키를_다른_요청이_넘겨받았으면_원래_요청의_오류가_그_키를_지우거나_덮지_않는다() {
        UUID serverError = UUID.randomUUID();
        UUID businessError = UUID.randomUUID();

        MvcTestResult first = post("/probe/write/handed-over-server-error", serverError, user, "{\"quantity\":3}");
        MvcTestResult second = post("/probe/write/handed-over-business-error", businessError, user, "{\"quantity\":3}");

        assertThat(first).hasStatus(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(second).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(row(serverError)).containsEntry("status", "IN_PROGRESS"); // 지우지 않았다
        assertThat(row(businessError)).containsEntry("status", "IN_PROGRESS"); // 오류 응답으로 덮지 않았다
    }

    @Test
    void 처리하는_사이_키를_다른_요청이_넘겨받았으면_이_처리는_되돌리고_409() {
        UUID key = UUID.randomUUID();

        MvcTestResult result = post("/probe/write/handed-over-ok", key, user, "{\"quantity\":3}");

        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("REQUEST_IN_PROGRESS");
        assertThat(writes()).isZero(); // 업무 처리는 되돌려졌다
        assertThat(row(key)).containsEntry("status", "IN_PROGRESS"); // 넘겨받은 요청의 키를 덮지 않았다
    }

    @Test
    void 끝난_키는_뒤늦은_오류_정리가_지우거나_덮지_않는다() {
        // 응답을 쓰다 실패하면(연결 끊김) 처리를 커밋한 뒤에 공통 예외 처리기가 오류 정리를 부른다
        for (int status : List.of(500, 400)) {
            UUID key = UUID.randomUUID();
            RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
            try {
                OffsetDateTime claimedAt =
                        store.claim(key, user, "probe.write", "h").orElseThrow();
                new TransactionTemplate(transactionManager).executeWithoutResult(s -> {
                    store.lock(key);
                    assertThat(store.complete(
                                    key, claimedAt, ResponseEntity.status(201).body(Map.of())))
                            .isTrue();
                });

                store.recordFailure(ResponseEntity.status(status).body(Map.of()));
            } finally {
                RequestContextHolder.resetRequestAttributes();
            }

            assertThat(row(key)).containsEntry("status", "DONE").containsEntry("response_status", 201);
        }
    }

    @Test
    void 방금_저장한_키는_잠금이_없어도_409() {
        UUID key = UUID.randomUUID();
        post("/probe/write/ok", key, user, "{\"quantity\":3}");
        leaveInProgress(key, "0 seconds");

        MvcTestResult result = post("/probe/write/ok", key, user, "{\"quantity\":3}");

        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("REQUEST_IN_PROGRESS");
        assertThat(calls).hasValue(1);
    }

    @Test
    void 업무_오류는_되돌리고_그_응답을_저장해_같은_키면_같은_오류를_준다() throws Exception {
        UUID key = UUID.randomUUID();

        MvcTestResult first = post("/probe/write/business-error", key, user, "{\"quantity\":3}");
        MvcTestResult second = post("/probe/write/business-error", key, user, "{\"quantity\":3}");

        assertThat(first).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(first).bodyJson().extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
        assertThat(second.getResponse().getContentAsString())
                .isEqualTo(first.getResponse().getContentAsString()); // 필드 순서까지 같다
        assertThat(calls).hasValue(1);
        assertThat(writes()).isZero(); // 업무 처리는 되돌려졌다
        assertThat(row(key)).containsEntry("status", "DONE").containsEntry("response_status", 400);
    }

    @Test
    void 서버_오류면_키를_지워_같은_키로_다시_처리할_수_있다() {
        UUID key = UUID.randomUUID();

        MvcTestResult first = post("/probe/write/server-error", key, user, "{\"quantity\":3}");

        assertThat(first).hasStatus(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(writes()).isZero();
        assertThat(store.find(key)).isEmpty();

        post("/probe/write/server-error", key, user, "{\"quantity\":3}");
        assertThat(calls).hasValue(2);
    }

    @Test
    void 키가_없으면_기록_없이_매번_처리한다() {
        post("/probe/write/ok", null, user, "{\"quantity\":3}");
        post("/probe/write/ok", null, user, "{\"quantity\":3}");

        assertThat(calls).hasValue(2);
    }

    @Test
    void 지난_7일이_넘은_키만_지운다() {
        UUID oldKey = UUID.randomUUID();
        UUID recentKey = UUID.randomUUID();
        insertKey(oldKey, "8 days");
        insertKey(recentKey, "6 days");

        store.deleteExpired();

        assertThat(store.find(oldKey)).isEmpty();
        assertThat(store.find(recentKey)).isPresent();
    }

    private MvcTestResult post(String uri, UUID key, UUID userId, String body) {
        var request = mvc.post()
                .uri(uri)
                .with(user("tester")) // 보안 필터를 지나게 한다. 요청자는 X-User로 바꿔 가며 검사한다
                .with(csrf())
                .header("X-User", userId.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        if (key != null) {
            request = request.header("Idempotency-Key", key.toString());
        }
        return request.exchange();
    }

    private int writes() {
        return jdbc.sql("SELECT count(*) FROM public.probe_writes")
                .query(Integer.class)
                .single();
    }

    private Map<String, Object> row(UUID key) {
        return jdbc.sql("SELECT status, response_status FROM common.idempotency_keys WHERE idempotency_key = :key")
                .param("key", key.toString())
                .query()
                .singleRow();
    }

    /** 끝난 키를 처리 중에 멈춘 것처럼 IN_PROGRESS로 되돌리고 저장 시각을 {@code age} 전으로 옮긴다. */
    private void leaveInProgress(UUID key, String age) {
        jdbc.sql("""
                        UPDATE common.idempotency_keys
                        SET status = 'IN_PROGRESS', response_status = NULL, response_body = NULL, completed_at = NULL,
                            created_at = now() - CAST(:age AS interval)
                        WHERE idempotency_key = :key
                        """).param("key", key.toString()).param("age", age).update();
    }

    private void insertKey(UUID key, String age) {
        jdbc.sql("""
                        INSERT INTO common.idempotency_keys (idempotency_key, user_id, action, request_hash, created_at)
                        VALUES (:key, :user, 'probe', 'h', now() - CAST(:age AS interval))
                        """)
                .param("key", key.toString())
                .param("user", user)
                .param("age", age)
                .update();
    }

    record ProbeRequest(int quantity) {}

    @RestController
    static class ProbeController {

        private final IdempotencyExecutor idempotency;
        private final JdbcClient jdbc;

        ProbeController(IdempotencyExecutor idempotency, JdbcClient jdbc) {
            this.idempotency = idempotency;
            this.jdbc = jdbc;
        }

        @PostMapping("/probe/write/{mode}")
        ResponseEntity<?> write(
                @PathVariable String mode,
                @RequestHeader(name = "Idempotency-Key", required = false) UUID key,
                @RequestHeader("X-User") UUID user,
                @RequestBody ProbeRequest request) {
            String action = mode.equals("other") ? "probe.other" : "probe.write";
            return idempotency.execute(key, user, action, request, () -> {
                calls.incrementAndGet();
                UUID id = UUID.randomUUID();
                jdbc.sql("INSERT INTO public.probe_writes (id) VALUES (:id)")
                        .param("id", id)
                        .update();
                switch (mode) {
                    case "slow" -> {
                        started.countDown();
                        await(release);
                    }
                    case "business-error" -> throw new BusinessException(ErrorCode.VALIDATION_FAILED);
                    case "server-error" -> throw new IllegalStateException("probe");
                    case "handed-over-ok" -> handOver(key);
                    case "handed-over-business-error" -> {
                        handOver(key);
                        throw new BusinessException(ErrorCode.VALIDATION_FAILED);
                    }
                    case "handed-over-server-error" -> {
                        handOver(key);
                        throw new IllegalStateException("probe");
                    }
                    default -> {}
                }
                return ResponseEntity.status(HttpStatus.CREATED)
                        .body(ApiResponse.created(Map.of("id", id, "quantity", request.quantity(), "list", List.of())));
            });
        }

        /** 처리하는 사이 다른 요청이 키를 넘겨받은 것처럼 저장 시각을 바꾼다. 업무 트랜잭션 밖(다른 스레드)에서 바로 커밋한다. */
        private void handOver(UUID key) {
            CompletableFuture.runAsync(
                            () -> jdbc.sql("""
                                    UPDATE common.idempotency_keys SET created_at = created_at + interval '1 second'
                                    WHERE idempotency_key = :key
                                    """).param("key", key.toString()).update())
                    .join();
        }

        private static void await(CountDownLatch latch) {
            try {
                latch.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
