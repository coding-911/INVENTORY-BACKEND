package kr.co.unipoint.asset.user;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.support.TestLogins;
import kr.co.unipoint.asset.support.TestcontainersConfiguration;
import kr.co.unipoint.asset.user.domain.Permission;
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

/** 역할 목록·상세, 권한 목록 (API 목록 "역할 목록", "역할 상세", "권한 목록", 권한 매트릭스 1.2·1.5). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RoleReadApiTest {

    private static final List<String> ALL_PERMISSIONS =
            Arrays.stream(Permission.values()).map(Enum::name).toList();

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    TestLogins logins;

    @BeforeEach
    void setUp() {
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
    }

    @Test
    void 역할_목록은_일반_사용자도_보고_코드_순이며_기본_역할_6개가_있다() throws IOException {
        logins.loginWithPermissions(); // 기본 역할 사이에 들어가는 코드(T_…)의 역할을 하나 더 둔다
        Cookie viewer = logins.loginAs("USER_BASIC");

        MvcTestResult result = mvc.get().uri("/api/v1/user/role").cookie(viewer).exchange();

        assertThat(result).hasStatus(HttpStatus.OK);
        List<String> codes =
                JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.data[*].code");
        assertThat(codes).isSorted();
        assertThat(codes)
                .containsSubsequence(
                        "ADMIN",
                        "OPERATOR_BASIC",
                        "OPERATOR_COST_EDIT",
                        "OPERATOR_COST_VIEW",
                        "USER_BASIC",
                        "USER_COST_VIEW");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data[?(@.code == 'ADMIN')].permissions")
                .asArray()
                .singleElement()
                .isEqualTo(ALL_PERMISSIONS);
    }

    @Test
    void 역할_목록에서_삭제된_역할은_빠진다() {
        String deleted = insertDeletedRole();
        Cookie viewer = logins.loginAs("USER_BASIC");

        MvcTestResult result = mvc.get().uri("/api/v1/user/role").cookie(viewer).exchange();

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data[*].code").asArray().doesNotContain(deleted);
    }

    @Test
    void 역할_하나는_Role_필드를_주고_권한은_권한_목록_순서다() {
        UUID id = roleId("OPERATOR_COST_VIEW");
        Cookie viewer = logins.loginAs("USER_BASIC");

        MvcTestResult result =
                mvc.get().uri("/api/v1/user/role/{id}", id).cookie(viewer).exchange();

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data.id").isEqualTo(id.toString());
        assertThat(result).bodyJson().extractingPath("$.data.code").isEqualTo("OPERATOR_COST_VIEW");
        assertThat(result).bodyJson().extractingPath("$.data.name").isEqualTo("영업 운영자");
        assertThat(result).bodyJson().extractingPath("$.data.description").isEqualTo("일반 운영자 + 금액 보기");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.permissions")
                .asArray()
                .containsExactly("PARTNER_MANAGE", "PRODUCT_MANAGE", "DOCUMENT_MANAGE", "STOCK_OPERATE", "COST_VIEW");
        assertThat(result).bodyJson().extractingPath("$.data.version").isEqualTo(0);
        assertThat(result).bodyJson().extractingPath("$.data.updatedAt").isNull();
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.createdAt")
                .asString()
                .endsWith("+09:00");
    }

    @Test
    void 삭제됐거나_없는_역할은_404() {
        UUID deleted = roleId(insertDeletedRole());
        Cookie viewer = logins.loginAs("USER_BASIC");

        assertThat(mvc.get().uri("/api/v1/user/role/{id}", deleted).cookie(viewer))
                .hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("NOT_FOUND");
        assertThat(mvc.get().uri("/api/v1/user/role/{id}", UUID.randomUUID()).cookie(viewer))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void 역할_id가_UUID가_아니면_400() {
        Cookie viewer = logins.loginAs("USER_BASIC");

        assertThat(mvc.get().uri("/api/v1/user/role/not-a-uuid").cookie(viewer)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void 권한_목록은_13개를_보여_주는_순서로_주고_코드의_Permission과_같다() {
        Cookie viewer = logins.loginAs("USER_BASIC");

        MvcTestResult result =
                mvc.get().uri("/api/v1/user/permission").cookie(viewer).exchange();

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data[*].code")
                .asArray()
                .containsExactlyElementsOf(ALL_PERMISSIONS);
        assertThat(result).bodyJson().extractingPath("$.data[0].name").isEqualTo("거래처 관리");
        assertThat(result).bodyJson().extractingPath("$.data[0].description").isEqualTo("거래처·담당자 등록·수정·삭제");
    }

    @Test
    void 로그인하지_않으면_401() {
        assertThat(mvc.get().uri("/api/v1/user/role")).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.get().uri("/api/v1/user/role/{id}", roleId("ADMIN"))).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.get().uri("/api/v1/user/permission")).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    private UUID roleId(String code) {
        return jdbc.sql("SELECT id FROM auth.roles WHERE code = :code")
                .param("code", code)
                .query(UUID.class)
                .single();
    }

    /** 삭제된 역할을 넣고 코드를 돌려준다. */
    private String insertDeletedRole() {
        String code = "DEL_"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        jdbc.sql("INSERT INTO auth.roles (code, name, deleted_at, deleted_by) VALUES (:code, :code, now(), uuidv7())")
                .param("code", code)
                .update();
        return code;
    }
}
