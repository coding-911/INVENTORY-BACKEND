package kr.co.unipoint.asset.user;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.io.ByteArrayInputStream;
import java.io.ObjectInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.support.TestcontainersConfiguration;
import kr.co.unipoint.asset.user.web.security.SessionUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** 로그인·로그아웃·내 정보 API와 세션 확인 (API 명세서 1.3·1.14, INV-80). 실제 보안 필터와 DB 세션으로 검사한다. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AuthApiTest {

    static final String PASSWORD = "pw-1234";

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Test
    void 로그인하면_내_정보와_HttpOnly_세션_쿠키를_주고_그_쿠키로_내_정보를_본다() {
        String loginId = newLoginId();
        UUID id = createUser(loginId, "OPERATOR_COST_VIEW", true, false);

        MvcTestResult login = login(loginId, PASSWORD);

        assertThat(login).hasStatus(HttpStatus.OK);
        assertThat(login).bodyJson().extractingPath("$.code").isEqualTo("OK");
        assertThat(login).bodyJson().extractingPath("$.data.id").isEqualTo(id.toString());
        assertThat(login).bodyJson().extractingPath("$.data.loginId").isEqualTo(loginId);
        assertThat(login).bodyJson().extractingPath("$.data.role.code").isEqualTo("OPERATOR_COST_VIEW");
        assertThat(login).bodyJson().extractingPath("$.data.role.name").isEqualTo("영업 운영자");
        assertThat(login).bodyJson().extractingPath("$.data.role.id").isNotNull();
        assertThat(login).bodyJson().doesNotHavePath("$.data.roles");
        // 권한 목록 순서(sort_order)대로 온다
        assertThat(login)
                .bodyJson()
                .extractingPath("$.data.permissions")
                .asArray()
                .containsExactly("PARTNER_MANAGE", "PRODUCT_MANAGE", "DOCUMENT_MANAGE", "STOCK_OPERATE", "COST_VIEW");
        assertThat(login).bodyJson().extractingPath("$.data.mustChangePassword").isEqualTo(false);
        Cookie session = login.getResponse().getCookie("SESSION");
        assertThat(session).isNotNull();
        assertThat(session.isHttpOnly()).isTrue();

        MvcTestResult me = mvc.get().uri("/api/v1/user/me").cookie(session).exchange();

        assertThat(me).hasStatus(HttpStatus.OK);
        assertThat(me).bodyJson().extractingPath("$.data.name").isEqualTo("테스트");
        assertThat(lastLoginAtIsSet(id)).isTrue();
    }

    @Test
    void 상태_확인은_로그인_없이_부르고_상태만_보인다() {
        // 배포 스크립트가 부른다(deploy/common.sh). 세부 정보(DB 등)는 보이지 않는다
        MvcTestResult health = mvc.get().uri("/actuator/health").exchange();

        assertThat(health).hasStatus(HttpStatus.OK);
        assertThat(health).bodyJson().extractingPath("$.status").isEqualTo("UP");
        assertThat(health).bodyJson().doesNotHavePath("$.components");
    }

    @Test
    void 역할의_권한을_바꾸면_세션을_끊지_않고_다음_요청부터_적용된다() {
        String roleCode = "T_R5_"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
        UUID roleId = jdbc.sql("INSERT INTO auth.roles (code, name) VALUES (:code, :code) RETURNING id")
                .param("code", roleCode)
                .query(UUID.class)
                .single();
        String loginId = newLoginId();
        createUser(loginId, roleCode, true, false);
        Cookie session = login(loginId, PASSWORD).getResponse().getCookie("SESSION");

        jdbc.sql("INSERT INTO auth.role_permissions (role_id, permission_code) VALUES (:roleId, 'COST_VIEW')")
                .param("roleId", roleId)
                .update();
        MvcTestResult me = mvc.get().uri("/api/v1/user/me").cookie(session).exchange();

        assertThat(me).hasStatus(HttpStatus.OK);
        assertThat(me).bodyJson().extractingPath("$.data.permissions").asArray().containsExactly("COST_VIEW");
    }

    @Test
    void 세션은_DB에_사용자_ID로_저장되고_마지막_요청_뒤_8시간이면_끝난다() {
        String loginId = newLoginId();
        UUID id = createUser(loginId, "USER_BASIC", true, false);

        login(loginId, PASSWORD);

        Integer maxInactive = jdbc.sql(
                        "SELECT max_inactive_interval FROM auth.spring_session WHERE principal_name = :id")
                .param("id", id.toString())
                .query(Integer.class)
                .single();
        assertThat(maxInactive).isEqualTo(8 * 60 * 60);
    }

    @Test
    void 세션에는_사용자_ID와_로그인_시각만_저장하고_권한은_넣지_않는다() throws Exception {
        String loginId = newLoginId();
        UUID id = createUser(loginId, "OPERATOR_COST_VIEW", true, false);

        login(loginId, PASSWORD);

        byte[] bytes =
                jdbc.sql("""
                        SELECT a.attribute_bytes
                        FROM auth.spring_session s
                        JOIN auth.spring_session_attributes a ON a.session_primary_id = s.primary_id
                        WHERE s.principal_name = :id AND a.attribute_name = 'SPRING_SECURITY_CONTEXT'
                        """).param("id", id.toString()).query(byte[].class).single();
        SecurityContext stored;
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
            stored = (SecurityContext) in.readObject();
        }
        assertThat(stored.getAuthentication().getPrincipal()).isInstanceOf(SessionUser.class);
        assertThat(((SessionUser) stored.getAuthentication().getPrincipal()).id())
                .isEqualTo(id);
        assertThat(stored.getAuthentication().getAuthorities()).isEmpty();
    }

    @Test
    void 비밀번호가_틀리거나_없는_아이디거나_삭제된_계정이면_모두_같은_401_LOGIN_FAILED() {
        String loginId = newLoginId();
        createUser(loginId, "OPERATOR_BASIC", true, false);
        String inactiveId = newLoginId();
        createUser(inactiveId, "OPERATOR_BASIC", false, false);
        String deletedId = newLoginId();
        UUID deleted = createUser(deletedId, "OPERATOR_BASIC", true, false);
        jdbc.sql("UPDATE auth.users SET deleted_at = now(), deleted_by = id WHERE id = :id")
                .param("id", deleted)
                .update();

        // 사용 중지 계정도 비밀번호가 틀리면 LOGIN_FAILED다. 그래야 사용 중지 여부로 아이디가 드러나지 않는다
        for (MvcTestResult result : new MvcTestResult[] {
            login(loginId, "wrong"),
            login("nobody-" + loginId, PASSWORD),
            login(inactiveId, "wrong"),
            login(deletedId, PASSWORD)
        }) {
            assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED);
            assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("LOGIN_FAILED");
            assertThat(result).bodyJson().extractingPath("$.message").isEqualTo("아이디 또는 비밀번호가 맞지 않습니다");
            assertThat(result.getResponse().getCookie("SESSION")).isNull();
        }
    }

    @Test
    void 비밀번호는_맞는데_사용_중지된_계정이면_403_ACCOUNT_INACTIVE이고_로그인되지_않는다() {
        String loginId = newLoginId();
        UUID id = createUser(loginId, "OPERATOR_BASIC", false, false);

        MvcTestResult result = login(loginId, PASSWORD);

        assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("ACCOUNT_INACTIVE");
        assertThat(result).bodyJson().extractingPath("$.message").isEqualTo("사용 중지된 계정입니다. 관리자에게 문의해 주세요");
        assertThat(result.getResponse().getCookie("SESSION")).isNull();
        assertThat(sessionCount(id)).isZero();
        assertThat(lastLoginAtIsSet(id)).isFalse();
    }

    @Test
    void 아이디_비밀번호가_비면_400_VALIDATION_FAILED() {
        MvcTestResult result = mvc.post()
                .uri("/api/v1/user/login")
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\":\"\"}")
                .exchange();

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.data.errors.length()").isEqualTo(2);
    }

    @Test
    void 로그인하지_않으면_401_UNAUTHENTICATED를_공통_형식으로() {
        MvcTestResult result = mvc.get().uri("/api/v1/user/me").exchange();

        assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("UNAUTHENTICATED");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.traceId")
                .asString()
                .matches("[0-9a-f]{32}");
    }

    @Test
    void CSRF_토큰_없이_로그인하면_403_FORBIDDEN이고_XSRF_TOKEN_쿠키값을_헤더로_보내면_된다() {
        String loginId = newLoginId();
        createUser(loginId, "OPERATOR_BASIC", true, false);

        MvcTestResult withoutToken = mvc.post()
                .uri("/api/v1/user/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(loginId, PASSWORD))
                .exchange();
        assertThat(withoutToken).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(withoutToken).bodyJson().extractingPath("$.code").isEqualTo("FORBIDDEN");

        // 프론트 흐름: 첫 요청에서 XSRF-TOKEN 쿠키를 받고, 쓰기 요청에 그 값을 X-XSRF-TOKEN 헤더로 보낸다
        Cookie xsrf = mvc.get().uri("/api/v1/user/me").exchange().getResponse().getCookie("XSRF-TOKEN");
        assertThat(xsrf).isNotNull();
        MvcTestResult withToken = mvc.post()
                .uri("/api/v1/user/login")
                .cookie(xsrf)
                .header("X-XSRF-TOKEN", xsrf.getValue())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(loginId, PASSWORD))
                .exchange();
        assertThat(withToken).hasStatus(HttpStatus.OK);
    }

    @Test
    void 로그아웃하면_세션이_끝나_같은_쿠키로_401() {
        String loginId = newLoginId();
        UUID id = createUser(loginId, "OPERATOR_BASIC", true, false);
        Cookie session = login(loginId, PASSWORD).getResponse().getCookie("SESSION");

        MvcTestResult logout = mvc.post()
                .uri("/api/v1/user/logout")
                .cookie(session)
                .with(xsrf())
                .exchange();

        assertThat(logout).hasStatus(HttpStatus.OK);
        assertThat(logout).bodyJson().extractingPath("$.code").isEqualTo("OK");
        assertThat(sessionCount(id)).isZero();
        assertThat(mvc.get().uri("/api/v1/user/me").cookie(session).exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void INV80_로그인한_뒤_tokens_valid_after가_기록되면_세션을_끊고_401() {
        String loginId = newLoginId();
        UUID id = createUser(loginId, "OPERATOR_BASIC", true, false);
        Cookie session = login(loginId, PASSWORD).getResponse().getCookie("SESSION");
        jdbc.sql("UPDATE auth.users SET tokens_valid_after = now() + interval '1 second' WHERE id = :id")
                .param("id", id)
                .update();

        MvcTestResult result = mvc.get().uri("/api/v1/user/me").cookie(session).exchange();

        assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("UNAUTHENTICATED");
        assertThat(sessionCount(id)).isZero();
    }

    @Test
    void INV80_tokens_valid_after보다_나중에_로그인한_세션은_쓸_수_있다() {
        String loginId = newLoginId();
        UUID id = createUser(loginId, "OPERATOR_BASIC", true, false);
        jdbc.sql("UPDATE auth.users SET tokens_valid_after = now() WHERE id = :id")
                .param("id", id)
                .update();
        Cookie session = login(loginId, PASSWORD).getResponse().getCookie("SESSION");

        assertThat(mvc.get().uri("/api/v1/user/me").cookie(session).exchange()).hasStatus(HttpStatus.OK);
    }

    @Test
    void 로그인한_뒤_사용_중지되거나_삭제되면_401() {
        String inactiveId = newLoginId();
        UUID inactive = createUser(inactiveId, "OPERATOR_BASIC", true, false);
        Cookie inactiveSession = login(inactiveId, PASSWORD).getResponse().getCookie("SESSION");
        String deletedId = newLoginId();
        UUID deleted = createUser(deletedId, "OPERATOR_BASIC", true, false);
        Cookie deletedSession = login(deletedId, PASSWORD).getResponse().getCookie("SESSION");

        jdbc.sql("UPDATE auth.users SET is_active = false WHERE id = :id")
                .param("id", inactive)
                .update();
        jdbc.sql("UPDATE auth.users SET deleted_at = now(), deleted_by = id WHERE id = :id")
                .param("id", deleted)
                .update();

        assertThat(mvc.get().uri("/api/v1/user/me").cookie(inactiveSession).exchange())
                .hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.get().uri("/api/v1/user/me").cookie(deletedSession).exchange())
                .hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void 비밀번호를_바꿔야_하면_내_정보와_로그아웃만_되고_나머지는_403_PASSWORD_CHANGE_REQUIRED() {
        String loginId = newLoginId();
        createUser(loginId, "OPERATOR_BASIC", true, true);
        MvcTestResult login = login(loginId, PASSWORD);
        Cookie session = login.getResponse().getCookie("SESSION");
        assertThat(login).bodyJson().extractingPath("$.data.mustChangePassword").isEqualTo(true);

        MvcTestResult me = mvc.get().uri("/api/v1/user/me").cookie(session).exchange();
        MvcTestResult other = mvc.get().uri("/api/v1/product").cookie(session).exchange();
        MvcTestResult logout = mvc.post()
                .uri("/api/v1/user/logout")
                .cookie(session)
                .with(xsrf())
                .exchange();

        assertThat(me).hasStatus(HttpStatus.OK);
        assertThat(other).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(other).bodyJson().extractingPath("$.code").isEqualTo("PASSWORD_CHANGE_REQUIRED");
        assertThat(logout).hasStatus(HttpStatus.OK);
    }

    @Test
    void 로그인_전에_있던_세션은_로그인하면_ID가_바뀐다() {
        String loginId = newLoginId();
        createUser(loginId, "OPERATOR_BASIC", true, false);
        Cookie before = login(loginId, PASSWORD).getResponse().getCookie("SESSION");

        MvcTestResult again = mvc.post()
                .uri("/api/v1/user/login")
                .cookie(before)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(loginId, PASSWORD))
                .exchange();

        Cookie after = again.getResponse().getCookie("SESSION");
        assertThat(after).isNotNull();
        assertThat(after.getValue()).isNotEqualTo(before.getValue());
        assertThat(mvc.get().uri("/api/v1/user/me").cookie(before).exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.get().uri("/api/v1/user/me").cookie(after).exchange()).hasStatus(HttpStatus.OK);
    }

    @Test
    void 비밀번호를_바꾸면_새_비밀번호로만_로그인되고_변경_필요_상태가_풀린다() {
        String loginId = newLoginId();
        UUID id = createUser(loginId, "OPERATOR_BASIC", true, true);
        Cookie session = login(loginId, PASSWORD).getResponse().getCookie("SESSION");

        MvcTestResult change = changePassword(session, PASSWORD, "새-비밀번호");

        assertThat(change).hasStatus(HttpStatus.OK);
        assertThat(change).bodyJson().extractingPath("$.code").isEqualTo("OK");
        assertThat(login(loginId, PASSWORD)).hasStatus(HttpStatus.UNAUTHORIZED);
        MvcTestResult again = login(loginId, "새-비밀번호");
        assertThat(again).hasStatus(HttpStatus.OK);
        assertThat(again).bodyJson().extractingPath("$.data.mustChangePassword").isEqualTo(false);
        assertThat(jdbc.sql(
                                "SELECT version = 1 AND updated_by = id AND updated_at IS NOT NULL FROM auth.users WHERE id = :id")
                        .param("id", id)
                        .query(Boolean.class)
                        .single())
                .isTrue();
    }

    @Test
    void INV80_비밀번호를_바꾸면_이_세션과_다른_PC의_세션이_모두_끊긴다() {
        String loginId = newLoginId();
        UUID id = createUser(loginId, "OPERATOR_BASIC", true, false);
        Cookie mine = login(loginId, PASSWORD).getResponse().getCookie("SESSION");
        Cookie otherPc = login(loginId, PASSWORD).getResponse().getCookie("SESSION");

        assertThat(changePassword(mine, PASSWORD, "새-비밀번호")).hasStatus(HttpStatus.OK);

        assertThat(mvc.get().uri("/api/v1/user/me").cookie(mine).exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.get().uri("/api/v1/user/me").cookie(otherPc).exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(sessionCount(id)).isZero();
    }

    @Test
    void 지금_비밀번호가_틀리면_400_PASSWORD_MISMATCH이고_비밀번호와_세션은_그대로다() {
        String loginId = newLoginId();
        createUser(loginId, "OPERATOR_BASIC", true, true);
        Cookie session = login(loginId, PASSWORD).getResponse().getCookie("SESSION");

        MvcTestResult change = changePassword(session, "wrong", "새-비밀번호");

        assertThat(change).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(change).bodyJson().extractingPath("$.code").isEqualTo("PASSWORD_MISMATCH");
        assertThat(change).bodyJson().extractingPath("$.message").isEqualTo("현재 비밀번호가 맞지 않습니다");
        MvcTestResult me = mvc.get().uri("/api/v1/user/me").cookie(session).exchange();
        assertThat(me).hasStatus(HttpStatus.OK);
        assertThat(me).bodyJson().extractingPath("$.data.mustChangePassword").isEqualTo(true);
        assertThat(login(loginId, PASSWORD)).hasStatus(HttpStatus.OK);
    }

    @Test
    void MS11_처음_로그인에서는_받은_비밀번호를_그대로_쓸_수_없고_그_뒤에는_같아도_바꿀_수_있다() {
        String loginId = newLoginId();
        createUser(loginId, "OPERATOR_BASIC", true, true);
        Cookie session = login(loginId, PASSWORD).getResponse().getCookie("SESSION");

        MvcTestResult same = changePassword(session, PASSWORD, PASSWORD);
        assertThat(same).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(same).bodyJson().extractingPath("$.code").isEqualTo("PASSWORD_UNCHANGED");
        assertThat(mvc.get().uri("/api/v1/user/me").cookie(session).exchange())
                .bodyJson()
                .extractingPath("$.data.mustChangePassword")
                .isEqualTo(true);

        String loginId2 = newLoginId();
        createUser(loginId2, "OPERATOR_BASIC", true, false);
        Cookie other = login(loginId2, PASSWORD).getResponse().getCookie("SESSION");
        assertThat(changePassword(other, PASSWORD, PASSWORD)).hasStatus(HttpStatus.OK);
        assertThat(login(loginId2, PASSWORD)).hasStatus(HttpStatus.OK);
    }

    @Test
    void 새_비밀번호가_비거나_72바이트를_넘으면_400_VALIDATION_FAILED() {
        String loginId = newLoginId();
        createUser(loginId, "OPERATOR_BASIC", true, false);
        Cookie session = login(loginId, PASSWORD).getResponse().getCookie("SESSION");

        MvcTestResult blank = changePassword(session, PASSWORD, " ");
        // 한글 25자 = 75바이트. 영문 72자(72바이트)는 받는다
        MvcTestResult tooLong = changePassword(session, PASSWORD, "가".repeat(25));
        MvcTestResult loginTooLong = login(loginId, "a".repeat(73));

        assertThat(blank).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(blank).bodyJson().extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
        assertThat(tooLong).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(tooLong).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("newPassword");
        assertThat(tooLong)
                .bodyJson()
                .extractingPath("$.data.errors[0].message")
                .isEqualTo("비밀번호는 72바이트(영문 72자, 한글 24자)까지 넣을 수 있습니다");
        // 로그인은 길이를 보지 않는다. 너무 긴 비밀번호는 다른 실패와 같은 401 LOGIN_FAILED다
        assertThat(loginTooLong).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(loginTooLong).bodyJson().extractingPath("$.code").isEqualTo("LOGIN_FAILED");
        assertThat(changePassword(session, PASSWORD, "a".repeat(72))).hasStatus(HttpStatus.OK);
    }

    @Test
    void 비밀번호_변경도_로그인과_CSRF_토큰이_필요하다() {
        String loginId = newLoginId();
        createUser(loginId, "OPERATOR_BASIC", true, false);
        Cookie session = login(loginId, PASSWORD).getResponse().getCookie("SESSION");

        MvcTestResult noLogin = mvc.post()
                .uri("/api/v1/user/me/password")
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(passwordBody(PASSWORD, "새-비밀번호"))
                .exchange();
        MvcTestResult noCsrf = mvc.post()
                .uri("/api/v1/user/me/password")
                .cookie(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content(passwordBody(PASSWORD, "새-비밀번호"))
                .exchange();

        assertThat(noLogin).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(noCsrf).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(login(loginId, PASSWORD)).hasStatus(HttpStatus.OK);
    }

    private MvcTestResult changePassword(Cookie session, String current, String next) {
        return mvc.post()
                .uri("/api/v1/user/me/password")
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(passwordBody(current, next))
                .exchange();
    }

    private static String passwordBody(String current, String next) {
        return "{\"currentPassword\":\"" + current + "\",\"newPassword\":\"" + next + "\"}";
    }

    private MvcTestResult login(String loginId, String password) {
        return mvc.post()
                .uri("/api/v1/user/login")
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(loginId, password))
                .exchange();
    }

    /**
     * 프론트처럼 {@code XSRF-TOKEN} 쿠키와 같은 값을 {@code X-XSRF-TOKEN} 헤더로 보낸다. 스프링 테스트의 {@code csrf()}는 보안 필터의 토큰
     * 저장소를 바꿔 버려 실제 쿠키 발급을 검사할 수 없어서 쓰지 않는다.
     */
    private static RequestPostProcessor xsrf() {
        String token = UUID.randomUUID().toString();
        return request -> {
            List<Cookie> cookies =
                    new ArrayList<>(request.getCookies() == null ? List.of() : List.of(request.getCookies()));
            cookies.add(new Cookie("XSRF-TOKEN", token));
            request.setCookies(cookies.toArray(Cookie[]::new));
            request.addHeader("X-XSRF-TOKEN", token);
            return request;
        };
    }

    private static String body(String loginId, String password) {
        return "{\"loginId\":\"" + loginId + "\",\"password\":\"" + password + "\"}";
    }

    private static String newLoginId() {
        return "u" + UUID.randomUUID().toString().substring(0, 8);
    }

    private UUID createUser(String loginId, String roleCode, boolean active, boolean mustChangePassword) {
        return jdbc.sql("""
                        INSERT INTO auth.users (login_id, name, password_hash, is_active, must_change_password, role_id, created_by)
                        SELECT :loginId, '테스트', :hash, :active, :mustChange, r.id, uuidv7()
                        FROM auth.roles r WHERE r.code = :roleCode AND r.deleted_at IS NULL
                        RETURNING id
                        """)
                .param("loginId", loginId)
                .param("hash", passwordEncoder.encode(PASSWORD))
                .param("active", active)
                .param("mustChange", mustChangePassword)
                .param("roleCode", roleCode)
                .query(UUID.class)
                .single();
    }

    private boolean lastLoginAtIsSet(UUID id) {
        return jdbc.sql("SELECT last_login_at IS NOT NULL FROM auth.users WHERE id = :id")
                .param("id", id)
                .query(Boolean.class)
                .single();
    }

    private int sessionCount(UUID id) {
        return jdbc.sql("SELECT count(*) FROM auth.spring_session WHERE principal_name = :id")
                .param("id", id.toString())
                .query(Integer.class)
                .single();
    }
}
