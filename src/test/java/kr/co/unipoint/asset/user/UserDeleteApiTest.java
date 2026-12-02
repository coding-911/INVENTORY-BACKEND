package kr.co.unipoint.asset.user;

import static kr.co.unipoint.asset.support.TestLogins.xsrf;
import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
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

/** 계정 삭제·회원 탈퇴 (API 목록 "계정 삭제", "회원 탈퇴", INV-80, API 명세서 1.6·1.9). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class UserDeleteApiTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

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
    void 로그인한_적이_없는_계정은_지워지고_조회에서_빠진다() {
        UUID id = newUser(basicRole, true);

        assertThat(delete(id, "{\"version\":0}")).hasStatus(HttpStatus.OK);

        assertThat(mvc.get().uri("/api/v1/user/" + id).cookie(manager)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(jdbc.sql("SELECT deleted_by FROM auth.users WHERE id = :id")
                        .param("id", id)
                        .query(UUID.class)
                        .single())
                .isEqualTo(managerId);
        assertThat(delete(id, "{\"version\":0}")).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void 로그인한_적이_있는_계정도_지워지고_그_사람의_세션은_끊긴다() throws Exception {
        Cookie target = logins.loginAs("USER_BASIC");
        UUID id = myId(target);

        assertThat(delete(id, "{\"version\":0}")).hasStatus(HttpStatus.OK);

        assertThat(mvc.get().uri("/api/v1/user/me").cookie(target)).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void 회원_탈퇴는_USER_MANAGE가_없어도_되고_세션이_끝난다() throws Exception {
        Cookie me = logins.loginAs("USER_BASIC");
        UUID id = myId(me);

        assertThat(withdraw(me, TestLogins.PASSWORD)).hasStatus(HttpStatus.OK);

        assertThat(mvc.get().uri("/api/v1/user/me").cookie(me)).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(jdbc.sql("SELECT deleted_by FROM auth.users WHERE id = :id")
                        .param("id", id)
                        .query(UUID.class)
                        .single())
                .isEqualTo(id);
    }

    @Test
    void 회원_탈퇴는_비밀번호가_틀리면_400_PASSWORD_MISMATCH이고_세션은_그대로다() {
        Cookie me = logins.loginAs("USER_BASIC");

        MvcTestResult result = withdraw(me, "wrong");
        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("PASSWORD_MISMATCH");
        assertThat(withdraw(me, "")).bodyJson().extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
        assertThat(mvc.get().uri("/api/v1/user/me").cookie(me)).hasStatus(HttpStatus.OK);
    }

    @Test
    void INV80_사용_중인_마지막_관리자는_탈퇴할_수_없다() throws Exception {
        Cookie admin = logins.loginAs("ADMIN");
        leaveOnlyAdmins(myId(admin));

        MvcTestResult result = withdraw(admin, TestLogins.PASSWORD);
        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("USER_LAST_ADMIN");
    }

    @Test
    void INV80_자기_계정은_400_USER_SELF_CHANGE() {
        MvcTestResult result = delete(managerId, "{\"version\":0}");
        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("USER_SELF_CHANGE");
    }

    @Test
    void INV80_사용_중인_마지막_관리자는_400_USER_LAST_ADMIN이고_사용_중지된_관리자는_지워진다() {
        UUID last = newUser(adminRole, true);
        UUID inactive = newUser(adminRole, false);
        leaveOnlyAdmins(last);

        MvcTestResult result = delete(last, "{\"version\":0}");
        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("USER_LAST_ADMIN");

        assertThat(delete(inactive, "{\"version\":0}")).hasStatus(HttpStatus.OK);
    }

    @Test
    void version이_없으면_400이고_다르면_409이며_없는_계정은_404() {
        UUID id = newUser(basicRole, true);

        assertThat(delete(id, "{}"))
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("version");
        MvcTestResult result = delete(id, "{\"version\":3}");
        assertThat(result).hasStatus(HttpStatus.CONFLICT);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("VERSION_CONFLICT");
        assertThat(delete(UUID.randomUUID(), "{\"version\":0}")).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void USER_MANAGE가_없으면_403() {
        Cookie operator = logins.loginAs("OPERATOR_BASIC");
        UUID id = newUser(basicRole, true);

        assertThat(mvc.delete()
                        .uri("/api/v1/user/" + id)
                        .cookie(operator)
                        .with(xsrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":0}"))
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

    /** 로그인한 적이 없는 계정. */
    private UUID newUser(UUID roleId, boolean active) {
        return jdbc.sql("""
                        INSERT INTO auth.users (login_id, name, password_hash, is_active, must_change_password, role_id, created_by)
                        VALUES (:loginId, '대상', 'x', :active, true, :roleId, uuidv7()) RETURNING id
                        """)
                .param("loginId", "u-" + UUID.randomUUID().toString().substring(0, 12))
                .param("active", active)
                .param("roleId", roleId)
                .query(UUID.class)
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

    private MvcTestResult withdraw(Cookie session, String password) {
        return mvc.delete()
                .uri("/api/v1/user/me")
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"" + password + "\"}")
                .exchange();
    }

    private MvcTestResult delete(UUID id, String body) {
        return mvc.delete()
                .uri("/api/v1/user/" + id)
                .cookie(manager)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }
}
