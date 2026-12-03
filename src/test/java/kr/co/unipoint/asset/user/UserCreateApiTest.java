package kr.co.unipoint.asset.user;

import static kr.co.unipoint.asset.support.TestLogins.xsrf;
import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import kr.co.unipoint.asset.support.TestLogins;
import kr.co.unipoint.asset.support.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 계정 만들기 (API 목록 "계정 만들기", 권한 매트릭스 1.5·1.6 R4, API 명세서 1.9·1.14). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class UserCreateApiTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    PlatformTransactionManager transactionManager;

    TestLogins logins;
    Cookie manager;
    UUID basicRole;

    @BeforeEach
    void setUp() {
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        manager = logins.loginWithPermissions("USER_MANAGE");
        basicRole = roleId("USER_BASIC");
    }

    @Test
    void 이메일_형식이_아니면_400() throws Exception {
        MvcTestResult result = create(manager, body(newLoginId(), "새 사람", "kim@vertiv", "first-pw", basicRole));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("email");
    }

    @Test
    void 만들면_201이고_비밀번호를_바꿔야_하는_상태로_시작한다() throws Exception {
        String loginId = newLoginId();

        MvcTestResult result = create(manager, body(loginId, "새 사람", "", "first-pw", basicRole));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.loginId").isEqualTo(loginId);
        assertThat(result).bodyJson().extractingPath("$.data.name").isEqualTo("새 사람");
        assertThat(result).bodyJson().extractingPath("$.data.email").isNull();
        assertThat(result).bodyJson().extractingPath("$.data.isActive").isEqualTo(true);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.mustChangePassword")
                .isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.data.role.code").isEqualTo("USER_BASIC");
        assertThat(result).bodyJson().extractingPath("$.data.lastLoginAt").isNull();
        assertThat(result).bodyJson().extractingPath("$.data.version").isEqualTo(0);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.createdAt")
                .asString()
                .endsWith("+09:00");

        String hash = jdbc.sql("SELECT password_hash FROM auth.users WHERE login_id = :loginId")
                .param("loginId", loginId)
                .query(String.class)
                .single();
        assertThat(hash).isNotEqualTo("first-pw");
        assertThat(passwordEncoder.matches("first-pw", hash)).isTrue();
        assertThat(jdbc.sql("""
                        SELECT u.created_by = m.id FROM auth.users u, auth.users m
                        WHERE u.login_id = :loginId AND m.id = :managerId
                        """)
                        .param("loginId", loginId)
                        .param("managerId", myId(manager))
                        .query(Boolean.class)
                        .single())
                .isTrue();
    }

    @Test
    void 만든_계정으로_로그인하면_비밀번호를_바꾸기_전에는_다른_API가_403() {
        String loginId = newLoginId();
        assertThat(create(manager, body(loginId, "새 사람", "new@example.com", "first-pw", basicRole)))
                .hasStatus(HttpStatus.CREATED);

        Cookie session = mvc.post()
                .uri("/api/v1/user/login")
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\":\"" + loginId + "\",\"password\":\"first-pw\"}")
                .exchange()
                .getResponse()
                .getCookie("SESSION");

        assertThat(mvc.get().uri("/api/v1/user/me").cookie(session))
                .bodyJson()
                .extractingPath("$.data.mustChangePassword")
                .isEqualTo(true);
        assertThat(mvc.get().uri("/api/v1/user/role").cookie(session))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("PASSWORD_CHANGE_REQUIRED");
    }

    @Test
    void 입력이_틀리면_400_VALIDATION_FAILED() {
        assertThat(create(manager, body(" ", "x", null, "pw", basicRole)))
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("loginId");
        assertThat(create(manager, body("a".repeat(51), "x", null, "pw", basicRole)))
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("loginId");
        assertThat(create(manager, body(newLoginId(), "x", null, "", basicRole)))
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("password");
        assertThat(create(manager, body(newLoginId(), "x", null, "가".repeat(25), basicRole)))
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("password");
        assertThat(create(manager, "{\"loginId\":\"" + newLoginId() + "\",\"name\":\"x\",\"password\":\"pw\"}"))
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("roleId");
    }

    @Test
    void 없거나_삭제된_역할이면_400_VALIDATION_FAILED() {
        UUID deletedRole = jdbc.sql("""
                        INSERT INTO auth.roles (code, name, deleted_at, deleted_by)
                        VALUES (:code, :code, now(), uuidv7()) RETURNING id
                        """)
                .param(
                        "code",
                        "D_"
                                + UUID.randomUUID()
                                        .toString()
                                        .replace("-", "")
                                        .substring(0, 12)
                                        .toUpperCase())
                .query(UUID.class)
                .single();

        for (UUID roleId : List.of(UUID.randomUUID(), deletedRole)) {
            MvcTestResult result = create(manager, body(newLoginId(), "x", null, "pw", roleId));
            assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
            assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
            assertThat(result)
                    .bodyJson()
                    .extractingPath("$.data.errors[0].field")
                    .isEqualTo("roleId");
            assertThat(result)
                    .bodyJson()
                    .extractingPath("$.data.errors[0].code")
                    .isEqualTo("NOT_FOUND");
        }
    }

    @Test
    void 로그인ID가_겹치면_400이고_삭제된_계정과도_겹치면_안_된다() {
        String loginId = newLoginId();
        assertThat(create(manager, body(loginId, "x", null, "pw", basicRole))).hasStatus(HttpStatus.CREATED);

        assertThat(create(manager, body(loginId, "y", null, "pw", basicRole)))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("USER_LOGIN_ID_DUPLICATE");

        jdbc.sql("UPDATE auth.users SET deleted_at = now(), deleted_by = id WHERE login_id = :loginId")
                .param("loginId", loginId)
                .update();
        assertThat(create(manager, body(loginId, "z", null, "pw", basicRole)))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("USER_LOGIN_ID_DUPLICATE");
    }

    @Test
    void 같은_로그인ID를_동시에_만들면_하나만_201이고_나머지는_USER_LOGIN_ID_DUPLICATE() throws Exception {
        String loginId = newLoginId();
        int threads = 4;
        CountDownLatch start = new CountDownLatch(1);
        Callable<String> task = () -> {
            start.await();
            MvcTestResult result = create(manager, body(loginId, "x", null, "pw", basicRole));
            return result.getResponse().getStatus() + " "
                    + JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.code");
        };
        List<String> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<String>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(task));
            }
            start.countDown();
            for (Future<String> future : futures) {
                results.add(future.get());
            }
        }

        assertThat(results).filteredOn("201 OK"::equals).hasSize(1);
        assertThat(results).filteredOn("400 USER_LOGIN_ID_DUPLICATE"::equals).hasSize(threads - 1);
    }

    /**
     * 역할 삭제가 역할 행을 잠그고 있는 사이에 그 역할로 계정을 만들면, 만들기는 삭제가 끝날 때까지 기다렸다가 없는 역할로 막힌다. 잠그지 않으면 삭제된 역할을 가진
     * 계정이 생긴다(외래 키는 소프트 삭제를 막지 못한다).
     */
    @Test
    void R4_역할을_지우는_중에_그_역할로_만들면_기다렸다가_400이고_계정은_생기지_않는다() throws Exception {
        UUID role = jdbc.sql("INSERT INTO auth.roles (code, name) VALUES (:code, :code) RETURNING id")
                .param(
                        "code",
                        "R_"
                                + UUID.randomUUID()
                                        .toString()
                                        .replace("-", "")
                                        .substring(0, 12)
                                        .toUpperCase())
                .query(UUID.class)
                .single();
        String loginId = newLoginId();
        TransactionTemplate tx = new TransactionTemplate(transactionManager);

        CompletableFuture<MvcTestResult> creating = tx.execute(status -> {
            jdbc.sql("SELECT id FROM auth.roles WHERE id = :id FOR UPDATE")
                    .param("id", role)
                    .query(UUID.class)
                    .single();
            CompletableFuture<MvcTestResult> future =
                    CompletableFuture.supplyAsync(() -> create(manager, body(loginId, "x", null, "pw", role)));
            waitUntilSomeoneWaitsForLock();
            jdbc.sql("UPDATE auth.roles SET deleted_at = now(), deleted_by = id WHERE id = :id")
                    .param("id", role)
                    .update();
            return future;
        });

        MvcTestResult result = creating.get(10, TimeUnit.SECONDS);
        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("roleId");
        assertThat(jdbc.sql("SELECT count(*) FROM auth.users WHERE login_id = :loginId")
                        .param("loginId", loginId)
                        .query(Integer.class)
                        .single())
                .isZero();
    }

    @Test
    void USER_MANAGE가_없으면_403() {
        Cookie operator = logins.loginAs("OPERATOR_BASIC");

        assertThat(create(operator, body(newLoginId(), "x", null, "pw", basicRole)))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    /**
     * 다른 연결이 행 잠금을 기다리기 시작할 때까지 (최대 5초). 트랜잭션 안에서는 {@code pg_stat_activity}를 처음 읽은 값으로 계속 보여 주므로 매번
     * {@code pg_stat_clear_snapshot()}으로 지운다.
     */
    private void waitUntilSomeoneWaitsForLock() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            jdbc.sql("SELECT pg_stat_clear_snapshot()").query(Object.class).list();
            boolean waiting = jdbc.sql("""
                            SELECT EXISTS (SELECT 1 FROM pg_stat_activity
                                           WHERE wait_event_type = 'Lock' AND query LIKE '%FOR KEY SHARE%')
                            """).query(Boolean.class).single();
            if (waiting) {
                return;
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
        throw new IllegalStateException("만들기 요청이 역할 잠금을 기다리지 않았다");
    }

    private UUID myId(Cookie session) throws java.io.UnsupportedEncodingException {
        String body = mvc.get()
                .uri("/api/v1/user/me")
                .cookie(session)
                .exchange()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        return UUID.fromString(JsonPath.read(body, "$.data.id"));
    }

    private UUID roleId(String code) {
        return jdbc.sql("SELECT id FROM auth.roles WHERE code = :code AND deleted_at IS NULL")
                .param("code", code)
                .query(UUID.class)
                .single();
    }

    private static String newLoginId() {
        return "c-" + UUID.randomUUID().toString().substring(0, 12);
    }

    private static String body(String loginId, String name, String email, String password, UUID roleId) {
        return "{\"loginId\":\"" + loginId + "\",\"name\":\"" + name + "\","
                + (email == null ? "" : "\"email\":\"" + email + "\",")
                + "\"password\":\"" + password + "\",\"roleId\":\"" + roleId + "\"}";
    }

    private MvcTestResult create(Cookie session, String body) {
        return mvc.post()
                .uri("/api/v1/user")
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }
}
