package kr.co.unipoint.asset.user;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.time.OffsetDateTime;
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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 사용자 목록·상세 (API 목록 "사용자 목록", "사용자 상세", API 명세서 1.7·3절). 다른 테스트의 계정과 섞이지 않게 테스트마다 로그인 ID에 붙인 표시로
 * 검색한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class UserReadApiTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    TestLogins logins;
    Cookie manager;
    String tag;

    @BeforeEach
    void setUp() {
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        manager = logins.loginWithPermissions("USER_MANAGE");
        tag = "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    @Test
    void 목록은_기본이_로그인ID_순이고_삭제된_계정은_빠진다() throws Exception {
        UUID b = insertUser(tag + "-b", "나", "b@example.com", "OPERATOR_BASIC", true, null);
        insertUser(tag + "-a", "가", null, "USER_BASIC", false, null);
        UUID deleted = insertUser(tag + "-c", "다", null, "USER_BASIC", true, null);
        jdbc.sql("UPDATE auth.users SET deleted_at = now(), deleted_by = id WHERE id = :id")
                .param("id", deleted)
                .update();

        MvcTestResult result = list("keyword=" + tag);

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.items[*].loginId")
                .asArray()
                .containsExactly(tag + "-a", tag + "-b");
        assertThat(result).bodyJson().extractingPath("$.data.page").isEqualTo(1);
        assertThat(result).bodyJson().extractingPath("$.data.size").isEqualTo(50);
        assertThat(result).bodyJson().extractingPath("$.data.totalCount").isEqualTo(2);
        assertThat(result).bodyJson().extractingPath("$.data.items[1].id").isEqualTo(b.toString());
        assertThat(result).bodyJson().extractingPath("$.data.items[1].email").isEqualTo("b@example.com");
        assertThat(result).bodyJson().extractingPath("$.data.items[1].isActive").isEqualTo(true);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.items[1].role.code")
                .isEqualTo("OPERATOR_BASIC");
        assertThat(result).bodyJson().extractingPath("$.data.items[0].isActive").isEqualTo(false);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.items[0].createdAt")
                .asString()
                .endsWith("+09:00");
        assertThat(result.getResponse().getContentAsString()).doesNotContain("password");
    }

    @Test
    void 검색어는_로그인ID나_이름에_대소문자_없이_들어_있으면_맞고_퍼센트는_글자_그대로다() {
        insertUser(tag + "-upper", "홍길동", null, "USER_BASIC", true, null);
        insertUser(tag + "-name", tag.toUpperCase() + " 이름", null, "USER_BASIC", true, null);
        insertUser(tag + "-pct", "100% 담당", null, "USER_BASIC", true, null);

        assertThat(list("keyword=" + tag.toUpperCase()))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(3);
        assertThat(list("keyword=" + tag + "-up"))
                .bodyJson()
                .extractingPath("$.data.items[*].loginId")
                .asArray()
                .containsExactly(tag + "-upper");
        assertThat(mvc.get()
                        .uri("/api/v1/user")
                        .queryParam("keyword", "0% 담")
                        .queryParam("role", "USER_BASIC")
                        .cookie(manager))
                .bodyJson()
                .extractingPath("$.data.items[*].loginId")
                .asArray()
                .contains(tag + "-pct");
        assertThat(mvc.get()
                        .uri("/api/v1/user")
                        .queryParam("keyword", tag + "%pct")
                        .cookie(manager))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(0);
    }

    @Test
    void 역할은_역할_코드로_여러_개_고를_수_있고_사용_여부로도_거른다() {
        insertUser(tag + "-1", "가", null, "USER_BASIC", true, null);
        insertUser(tag + "-2", "나", null, "OPERATOR_BASIC", true, null);
        insertUser(tag + "-3", "다", null, "ADMIN", false, null);

        assertThat(list("keyword=" + tag + "&role=USER_BASIC&role=ADMIN"))
                .bodyJson()
                .extractingPath("$.data.items[*].loginId")
                .asArray()
                .containsExactly(tag + "-1", tag + "-3");
        assertThat(list("keyword=" + tag + "&isActive=false"))
                .bodyJson()
                .extractingPath("$.data.items[*].loginId")
                .asArray()
                .containsExactly(tag + "-3");
        assertThat(list("keyword=" + tag + "&role=NO_SUCH_ROLE"))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(0);
    }

    @Test
    void 페이지는_1부터이고_한_페이지는_최대_200건() {
        for (int i = 1; i <= 5; i++) {
            insertUser(tag + "-" + i, "이름" + i, null, "USER_BASIC", true, null);
        }

        MvcTestResult second = list("keyword=" + tag + "&page=2&size=2");

        assertThat(second)
                .bodyJson()
                .extractingPath("$.data.items[*].loginId")
                .asArray()
                .containsExactly(tag + "-3", tag + "-4");
        assertThat(second).bodyJson().extractingPath("$.data.page").isEqualTo(2);
        assertThat(second).bodyJson().extractingPath("$.data.totalCount").isEqualTo(5);
        assertThat(list("keyword=" + tag + "&size=500"))
                .bodyJson()
                .extractingPath("$.data.size")
                .isEqualTo(200);
        assertThat(list("keyword=" + tag + "&page=9"))
                .bodyJson()
                .extractingPath("$.data.items")
                .asArray()
                .isEmpty();
    }

    @Test
    void 정렬은_정한_항목만_되고_빈_마지막_로그인은_어느_방향이든_뒤로_간다() {
        OffsetDateTime now = OffsetDateTime.now();
        insertUser(tag + "-a", "다", null, "USER_BASIC", true, now.minusDays(2));
        insertUser(tag + "-b", "가", null, "USER_BASIC", true, null);
        insertUser(tag + "-c", "나", null, "USER_BASIC", true, now.minusDays(1));

        assertThat(list("keyword=" + tag + "&sort=name,desc"))
                .bodyJson()
                .extractingPath("$.data.items[*].loginId")
                .asArray()
                .containsExactly(tag + "-a", tag + "-c", tag + "-b");
        assertThat(list("keyword=" + tag + "&sort=lastLoginAt,desc"))
                .bodyJson()
                .extractingPath("$.data.items[*].loginId")
                .asArray()
                .containsExactly(tag + "-c", tag + "-a", tag + "-b");
        assertThat(list("keyword=" + tag + "&sort=lastLoginAt,asc"))
                .bodyJson()
                .extractingPath("$.data.items[*].loginId")
                .asArray()
                .containsExactly(tag + "-a", tag + "-c", tag + "-b");

        MvcTestResult notSortable = list("keyword=" + tag + "&sort=passwordHash,asc");
        assertThat(notSortable).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(notSortable).bodyJson().extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
        assertThat(notSortable)
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("sort");
        assertThat(notSortable)
                .bodyJson()
                .extractingPath("$.data.errors[0].code")
                .isEqualTo("NOT_SORTABLE");
    }

    @Test
    void 하나_조회는_User를_주고_없거나_삭제된_계정은_404() {
        UUID id = insertUser(tag + "-one", "한 사람", "one@example.com", "OPERATOR_BASIC", true, null);
        UUID deleted = insertUser(tag + "-gone", "지운 사람", null, "USER_BASIC", true, null);
        jdbc.sql("UPDATE auth.users SET deleted_at = now(), deleted_by = id WHERE id = :id")
                .param("id", deleted)
                .update();

        MvcTestResult result =
                mvc.get().uri("/api/v1/user/{id}", id).cookie(manager).exchange();

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data.loginId").isEqualTo(tag + "-one");
        assertThat(result).bodyJson().extractingPath("$.data.name").isEqualTo("한 사람");
        assertThat(result).bodyJson().extractingPath("$.data.role.name").isNotNull();
        assertThat(result).bodyJson().extractingPath("$.data.lastLoginAt").isNull();
        assertThat(result).bodyJson().extractingPath("$.data.updatedAt").isNull();
        assertThat(result).bodyJson().extractingPath("$.data.version").isEqualTo(0);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.mustChangePassword")
                .isEqualTo(false);
        assertThat(mvc.get().uri("/api/v1/user/{id}", deleted).cookie(manager)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(mvc.get().uri("/api/v1/user/{id}", UUID.randomUUID()).cookie(manager))
                .hasStatus(HttpStatus.NOT_FOUND);
        assertThat(mvc.get().uri("/api/v1/user/not-a-uuid").cookie(manager)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void USER_MANAGE가_없으면_403이고_로그인하지_않았으면_401() {
        Cookie operator = logins.loginAs("OPERATOR_BASIC");
        UUID id = insertUser(tag + "-x", "가", null, "USER_BASIC", true, null);

        assertThat(mvc.get().uri("/api/v1/user").cookie(operator)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.get().uri("/api/v1/user/{id}", id).cookie(operator)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.get().uri("/api/v1/user")).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.get().uri("/api/v1/user/me").cookie(operator)).hasStatus(HttpStatus.OK);
    }

    private MvcTestResult list(String query) {
        return mvc.get().uri("/api/v1/user?" + query).cookie(manager).exchange();
    }

    private UUID insertUser(
            String loginId, String name, String email, String roleCode, boolean active, OffsetDateTime lastLoginAt) {
        return jdbc.sql("""
                        INSERT INTO auth.users (login_id, name, email, password_hash, is_active, last_login_at, role_id, created_by)
                        SELECT :loginId, :name, :email, 'x', :active, :lastLoginAt, r.id, uuidv7()
                        FROM auth.roles r WHERE r.code = :roleCode AND r.deleted_at IS NULL
                        RETURNING id
                        """)
                .param("loginId", loginId)
                .param("name", name)
                .param("email", email)
                .param("active", active)
                .param("lastLoginAt", lastLoginAt)
                .param("roleCode", roleCode)
                .query(UUID.class)
                .single();
    }
}
