package kr.co.unipoint.asset.user;

import static kr.co.unipoint.asset.support.TestLogins.xsrf;
import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import kr.co.unipoint.asset.support.TestLogins;
import kr.co.unipoint.asset.support.TestcontainersConfiguration;
import org.junit.jupiter.api.AfterEach;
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

/** 계정 수정 (API 목록 "계정 수정", INV-80, API 명세서 1.6·1.9). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class UserUpdateApiTest {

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
    UUID managerId;
    UUID basicRole;
    UUID adminRole;

    /** 마지막 관리자 테스트가 잠시 사용 중지한 다른 관리자들. 끝나면 되돌린다. */
    final List<UUID> parkedAdmins = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        manager = logins.loginWithPermissions("USER_MANAGE");
        managerId = myId(manager);
        basicRole = roleId("USER_BASIC");
        adminRole = roleId("ADMIN");
    }

    @AfterEach
    void restoreAdmins() {
        if (!parkedAdmins.isEmpty()) {
            jdbc.sql("UPDATE auth.users SET is_active = true WHERE id IN (:ids)")
                    .param("ids", parkedAdmins)
                    .update();
        }
    }

    @Test
    void 이름_이메일만_바꾸면_200이고_그_사람의_로그인은_유지된다() throws Exception {
        Cookie target = logins.loginAs("USER_BASIC");
        UUID id = myId(target);
        assertThat(update(id, "{\"version\":0,\"email\":\"a@example.com\"}")).hasStatus(HttpStatus.OK);

        MvcTestResult result = update(id, "{\"version\":1,\"name\":\"바뀐 이름\",\"email\":\" \"}");

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data.name").isEqualTo("바뀐 이름");
        assertThat(result).bodyJson().extractingPath("$.data.email").isNull();
        assertThat(result).bodyJson().extractingPath("$.data.version").isEqualTo(2);
        assertThat(result).bodyJson().extractingPath("$.data.role.code").isEqualTo("USER_BASIC");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.updatedAt")
                .asString()
                .endsWith("+09:00");
        assertThat(mvc.get().uri("/api/v1/user/me").cookie(target)).hasStatus(HttpStatus.OK);
        assertThat(jdbc.sql("SELECT updated_by FROM auth.users WHERE id = :id")
                        .param("id", id)
                        .query(UUID.class)
                        .single())
                .isEqualTo(managerId);
        assertThat(tokensValidAfterIsSet(id)).isFalse();
    }

    @Test
    void INV80_역할을_바꾸면_그_사람은_바로_로그아웃된다() throws Exception {
        Cookie target = logins.loginAs("USER_BASIC");
        UUID id = myId(target);

        MvcTestResult result = update(id, "{\"version\":0,\"roleId\":\"" + roleId("OPERATOR_BASIC") + "\"}");

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data.role.code").isEqualTo("OPERATOR_BASIC");
        assertThat(tokensValidAfterIsSet(id)).isTrue();
        assertThat(mvc.get().uri("/api/v1/user/me").cookie(target)).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void MS10_역할_배정과_사용_여부를_바꾸면_변경_이력에_역할_이름으로_남는다() throws Exception {
        Cookie target = logins.loginAs("USER_BASIC");
        UUID id = myId(target);
        assertThat(update(id, "{\"version\":0,\"roleId\":\"" + roleId("OPERATOR_BASIC") + "\",\"isActive\":false}"))
                .hasStatus(HttpStatus.OK);

        Cookie auditor = logins.loginWithPermissions("AUDIT_VIEW");
        MvcTestResult history = mvc.get()
                .uri("/api/v1/admin/change-history?targetType=USER&targetId={id}", id)
                .cookie(auditor)
                .exchange();

        assertThat(history).hasStatus(HttpStatus.OK);
        assertThat(history).bodyJson().extractingPath("$.data.totalCount").isEqualTo(2);
        assertThat(history)
                .bodyJson()
                .extractingPath("$.data.items[*].field")
                .asArray()
                .containsExactlyInAnyOrder("roleId", "isActive");
        assertThat(history)
                .bodyJson()
                .extractingPath("$.data.items[?(@.field == 'roleId')].newValue")
                .asArray()
                .containsExactly(roleName("OPERATOR_BASIC"));
    }

    private String roleName(String code) {
        return jdbc.sql("SELECT name FROM auth.roles WHERE code = :code")
                .param("code", code)
                .query(String.class)
                .single();
    }

    @Test
    void INV80_사용_중지하면_그_사람은_바로_로그아웃된다() throws Exception {
        Cookie target = logins.loginAs("USER_BASIC");
        UUID id = myId(target);

        MvcTestResult result = update(id, "{\"version\":0,\"isActive\":false}");

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data.isActive").isEqualTo(false);
        assertThat(mvc.get().uri("/api/v1/user/me").cookie(target)).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void 로그인ID는_남의_것도_자기_것도_바뀌지_않는다() throws Exception {
        Cookie target = logins.loginAs("USER_BASIC");
        UUID id = myId(target);
        String targetLoginId = loginIdOf(id);
        String managerLoginId = loginIdOf(managerId);

        for (UUID who : List.of(id, managerId)) {
            MvcTestResult result = update(who, "{\"version\":0,\"loginId\":\"" + newLoginId() + "\",\"name\":\"이름\"}");
            assertThat(result).hasStatus(HttpStatus.OK);
            assertThat(result).bodyJson().extractingPath("$.data.name").isEqualTo("이름");
        }

        assertThat(loginIdOf(id)).isEqualTo(targetLoginId);
        assertThat(loginIdOf(managerId)).isEqualTo(managerLoginId);
        assertThat(tokensValidAfterIsSet(id)).isFalse();
        assertThat(mvc.get().uri("/api/v1/user/me").cookie(target)).hasStatus(HttpStatus.OK);
    }

    @Test
    void 지금과_같은_값을_보내면_바꾸지_않은_것으로_보고_로그인도_유지된다() throws Exception {
        Cookie target = logins.loginAs("USER_BASIC");
        UUID id = myId(target);

        assertThat(update(id, "{\"version\":0,\"roleId\":\"" + basicRole + "\",\"isActive\":true}"))
                .hasStatus(HttpStatus.OK);

        assertThat(tokensValidAfterIsSet(id)).isFalse();
        assertThat(mvc.get().uri("/api/v1/user/me").cookie(target)).hasStatus(HttpStatus.OK);
    }

    @Test
    void 입력이_틀리면_400_VALIDATION_FAILED() {
        UUID id = newUser(basicRole);

        assertThat(update(id, "{\"name\":\"x\"}"))
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("version");
        assertThat(update(id, "{\"version\":0,\"name\":\" \"}"))
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("name");
        assertThat(update(id, "{\"version\":0,\"name\":\"" + "a".repeat(101) + "\"}"))
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("name");
        assertThat(update(id, "{\"version\":0,\"email\":\"kim.vertiv.com\"}"))
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("email");
    }

    @Test
    void 없는_계정은_404이고_version이_다르면_409() {
        assertThat(update(UUID.randomUUID(), "{\"version\":0,\"name\":\"x\"}")).hasStatus(HttpStatus.NOT_FOUND);

        UUID id = newUser(basicRole);
        MvcTestResult result = update(id, "{\"version\":3,\"name\":\"x\"}");
        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("VERSION_CONFLICT");
    }

    @Test
    void 없거나_삭제된_역할이면_400_VALIDATION_FAILED() {
        UUID deletedRole =
                jdbc.sql("""
                        INSERT INTO auth.roles (code, name, deleted_at, deleted_by)
                        VALUES (:code, :code, now(), uuidv7()) RETURNING id
                        """).param("code", newRoleCode()).query(UUID.class).single();
        UUID id = newUser(basicRole);

        for (UUID roleId : List.of(UUID.randomUUID(), deletedRole)) {
            MvcTestResult result = update(id, "{\"version\":0,\"roleId\":\"" + roleId + "\"}");
            assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
            assertThat(result)
                    .bodyJson()
                    .extractingPath("$.data.errors[0].field")
                    .isEqualTo("roleId");
        }
    }

    @Test
    void INV80_자기_역할_사용_여부를_바꾸면_400_USER_SELF_CHANGE이고_이름은_바꿀_수_있다() {
        for (String body :
                List.of("{\"version\":0,\"roleId\":\"" + basicRole + "\"}", "{\"version\":0,\"isActive\":false}")) {
            MvcTestResult result = update(managerId, body);
            assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
            assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("USER_SELF_CHANGE");
        }

        assertThat(update(managerId, "{\"version\":0,\"name\":\"내 이름\",\"isActive\":true}"))
                .hasStatus(HttpStatus.OK);
        assertThat(mvc.get().uri("/api/v1/user/me").cookie(manager)).hasStatus(HttpStatus.OK);
    }

    @Test
    void INV80_사용_중인_마지막_관리자의_역할을_바꾸거나_사용_중지하면_400_USER_LAST_ADMIN() {
        UUID last = newUser(adminRole);
        leaveOnlyAdmins(last);

        for (String body :
                List.of("{\"version\":0,\"roleId\":\"" + basicRole + "\"}", "{\"version\":0,\"isActive\":false}")) {
            MvcTestResult result = update(last, body);
            assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
            assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("USER_LAST_ADMIN");
        }
        assertThat(activeAdmins()).isEqualTo(1);
    }

    @Test
    void INV80_다른_관리자가_있거나_사용_중지된_관리자면_바꿀_수_있다() {
        UUID first = newUser(adminRole);
        UUID second = newUser(adminRole);
        UUID inactive = newUser(adminRole);
        leaveOnlyAdmins(first, second);
        jdbc.sql("UPDATE auth.users SET is_active = false WHERE id = :id")
                .param("id", inactive)
                .update();

        assertThat(update(first, "{\"version\":0,\"isActive\":false}")).hasStatus(HttpStatus.OK);
        assertThat(update(inactive, "{\"version\":0,\"roleId\":\"" + basicRole + "\"}"))
                .hasStatus(HttpStatus.OK);
        assertThat(activeAdmins()).isEqualTo(1);
    }

    /**
     * 사용 중인 관리자가 둘뿐일 때 둘을 동시에 일반 역할로 바꾸면 하나만 된다. 관리자 역할 행을 잠그지 않으면 둘 다 "다른 관리자가 있다"고 보고 관리자가 없어진다. 시험
     * 쪽이 관리자 역할 행을 먼저 잠가 두 요청이 모두 그 잠금을 기다리는 것을 확인한 뒤 풀어 준다.
     */
    @Test
    void INV80_마지막_두_관리자를_동시에_바꾸면_하나만_되고_관리자가_한_명_남는다() throws Exception {
        UUID first = newUser(adminRole);
        UUID second = newUser(adminRole);
        leaveOnlyAdmins(first, second);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);

        List<CompletableFuture<MvcTestResult>> demoting = tx.execute(status -> {
            jdbc.sql("SELECT id FROM auth.roles WHERE id = :id FOR UPDATE")
                    .param("id", adminRole)
                    .query(UUID.class)
                    .single();
            List<CompletableFuture<MvcTestResult>> futures = new ArrayList<>();
            for (UUID id : List.of(first, second)) {
                futures.add(CompletableFuture.supplyAsync(
                        () -> update(id, "{\"version\":0,\"roleId\":\"" + basicRole + "\"}")));
            }
            waitUntilWaitingForAdminLock(2);
            return futures;
        });

        List<String> codes = new ArrayList<>();
        for (CompletableFuture<MvcTestResult> future : demoting) {
            MvcTestResult result = future.get(10, TimeUnit.SECONDS);
            codes.add(result.getResponse().getStatus() + " "
                    + JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.code"));
        }
        assertThat(codes).containsExactlyInAnyOrder("200 OK", "400 USER_LAST_ADMIN");
        assertThat(activeAdmins()).isEqualTo(1);
    }

    @Test
    void USER_MANAGE가_없으면_403() {
        Cookie operator = logins.loginAs("OPERATOR_BASIC");
        UUID id = newUser(basicRole);

        assertThat(mvc.patch()
                        .uri("/api/v1/user/" + id)
                        .cookie(operator)
                        .with(xsrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":0,\"name\":\"x\"}"))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    /** 주어진 계정 말고 사용 중인 관리자를 모두 잠시 사용 중지한다. {@link #restoreAdmins}가 되돌린다. */
    private void leaveOnlyAdmins(UUID... keep) {
        parkedAdmins.addAll(jdbc.sql("""
                        UPDATE auth.users SET is_active = false
                        WHERE role_id = :adminRole AND is_active AND deleted_at IS NULL AND id NOT IN (:keep)
                        RETURNING id
                        """)
                .param("adminRole", adminRole)
                .param("keep", List.of(keep))
                .query(UUID.class)
                .list());
    }

    private int activeAdmins() {
        return jdbc.sql("""
                        SELECT count(*) FROM auth.users
                        WHERE role_id = :adminRole AND is_active AND deleted_at IS NULL
                        """).param("adminRole", adminRole).query(Integer.class).single();
    }

    /**
     * 다른 연결 {@code count}개가 관리자 역할 행 잠금을 기다리기 시작할 때까지 (최대 5초). 트랜잭션 안에서는 {@code pg_stat_activity}를 처음 읽은
     * 값으로 계속 보여 주므로 매번 {@code pg_stat_clear_snapshot()}으로 지운다.
     */
    private void waitUntilWaitingForAdminLock(int count) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            jdbc.sql("SELECT pg_stat_clear_snapshot()").query(Object.class).list();
            int waiting = jdbc.sql("""
                            SELECT count(*) FROM pg_stat_activity
                            WHERE wait_event_type = 'Lock' AND query LIKE '%FOR UPDATE%' AND pid <> pg_backend_pid()
                            """).query(Integer.class).single();
            if (waiting >= count) {
                return;
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
        throw new IllegalStateException("수정 요청이 관리자 역할 잠금을 기다리지 않았다");
    }

    private boolean tokensValidAfterIsSet(UUID id) {
        return jdbc.sql("SELECT tokens_valid_after IS NOT NULL FROM auth.users WHERE id = :id")
                .param("id", id)
                .query(Boolean.class)
                .single();
    }

    private UUID newUser(UUID roleId) {
        return jdbc.sql("""
                        INSERT INTO auth.users (login_id, name, password_hash, is_active, must_change_password, role_id, created_by)
                        VALUES (:loginId, '대상', 'x', true, false, :roleId, uuidv7()) RETURNING id
                        """)
                .param("loginId", newLoginId())
                .param("roleId", roleId)
                .query(UUID.class)
                .single();
    }

    private String loginIdOf(UUID id) {
        return jdbc.sql("SELECT login_id FROM auth.users WHERE id = :id")
                .param("id", id)
                .query(String.class)
                .single();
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

    private static String newRoleCode() {
        return "D_"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    }

    private static String newLoginId() {
        return "u-" + UUID.randomUUID().toString().substring(0, 12);
    }

    private MvcTestResult update(UUID id, String body) {
        return mvc.patch()
                .uri("/api/v1/user/" + id)
                .cookie(manager)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }
}
