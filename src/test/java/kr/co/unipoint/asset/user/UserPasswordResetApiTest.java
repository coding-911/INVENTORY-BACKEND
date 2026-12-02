package kr.co.unipoint.asset.user;

import static kr.co.unipoint.asset.support.TestLogins.xsrf;
import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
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

/** 비밀번호 초기화 (API 목록 "비밀번호 초기화", API 명세서 1.14, #100). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class UserPasswordResetApiTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    TestLogins logins;
    Cookie manager;

    @BeforeEach
    void setUp() {
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        manager = logins.loginWithPermissions("USER_MANAGE");
    }

    @Test
    void 초기화하면_기존_세션이_끊기고_새_비밀번호로_로그인한_뒤_비밀번호를_바꿔야_한다() throws Exception {
        Cookie target = logins.loginAs("USER_BASIC");
        UUID id = myId(target);
        String loginId = jdbc.sql("SELECT login_id FROM auth.users WHERE id = :id")
                .param("id", id)
                .query(String.class)
                .single();

        assertThat(reset(id, "{\"newPassword\":\"새비번-1\"}")).hasStatus(HttpStatus.OK);

        assertThat(mvc.get().uri("/api/v1/user/me").cookie(target)).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(login(loginId, TestLogins.PASSWORD)).hasStatus(HttpStatus.UNAUTHORIZED);
        MvcTestResult loggedIn = login(loginId, "새비번-1");
        assertThat(loggedIn).hasStatus(HttpStatus.OK);
        assertThat(loggedIn)
                .bodyJson()
                .extractingPath("$.data.mustChangePassword")
                .isEqualTo(true);
        Cookie session = loggedIn.getResponse().getCookie("SESSION");
        MvcTestResult other = mvc.get().uri("/api/v1/user/role").cookie(session).exchange();
        assertThat(other).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(other).bodyJson().extractingPath("$.code").isEqualTo("PASSWORD_CHANGE_REQUIRED");
    }

    @Test
    void 비밀번호가_비었거나_72바이트를_넘으면_400이고_없는_계정은_404() throws Exception {
        UUID id = myId(logins.loginAs("USER_BASIC"));

        for (String body :
                new String[] {"{}", "{\"newPassword\":\" \"}", "{\"newPassword\":\"" + "가".repeat(25) + "\"}"}) {
            MvcTestResult result = reset(id, body);
            assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
            assertThat(result)
                    .bodyJson()
                    .extractingPath("$.data.errors[0].field")
                    .isEqualTo("newPassword");
        }
        assertThat(reset(UUID.randomUUID(), "{\"newPassword\":\"x\"}")).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void USER_MANAGE가_없으면_403() throws Exception {
        Cookie operator = logins.loginAs("OPERATOR_BASIC");
        UUID id = myId(logins.loginAs("USER_BASIC"));

        assertThat(mvc.post()
                        .uri("/api/v1/user/" + id + "/password-reset")
                        .cookie(operator)
                        .with(xsrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newPassword\":\"x\"}"))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    private MvcTestResult reset(UUID id, String body) {
        return mvc.post()
                .uri("/api/v1/user/" + id + "/password-reset")
                .cookie(manager)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private MvcTestResult login(String loginId, String password) {
        return mvc.post()
                .uri("/api/v1/user/login")
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\":\"" + loginId + "\",\"password\":\"" + password + "\"}")
                .exchange();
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
}
