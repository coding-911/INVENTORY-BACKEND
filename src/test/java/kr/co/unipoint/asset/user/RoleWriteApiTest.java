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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 역할 만들기·수정·삭제 (API 목록 "역할 만들기", "역할 수정", "역할 삭제", 권한 매트릭스 1.5·1.6 R1·R3·R4·R5, INV-88, API 명세서 1.6·1.9).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RoleWriteApiTest {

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
    void 만들면_201이고_권한은_권한_목록_순서_빈_설명은_값_없음() {
        String code = newCode();

        MvcTestResult result = create(
                manager,
                "{\"code\":\"" + code + "\",\"name\":\"" + code + " 이름\",\"description\":\"  \","
                        + "\"permissions\":[\"COST_VIEW\",\"PARTNER_MANAGE\",\"COST_VIEW\"]}");

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.code").isEqualTo(code);
        assertThat(result).bodyJson().extractingPath("$.data.name").isEqualTo(code + " 이름");
        assertThat(result).bodyJson().extractingPath("$.data.description").isNull();
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.permissions")
                .asArray()
                .containsExactly("PARTNER_MANAGE", "COST_VIEW");
        assertThat(result).bodyJson().extractingPath("$.data.version").isEqualTo(0);
        assertThat(result).bodyJson().extractingPath("$.data.updatedAt").isNull();
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.createdAt")
                .asString()
                .endsWith("+09:00");
        assertThat(jdbc.sql("SELECT description IS NULL AND created_by IS NOT NULL FROM auth.roles WHERE code = :code")
                        .param("code", code)
                        .query(Boolean.class)
                        .single())
                .isTrue();
    }

    @Test
    void 권한을_보내지_않으면_권한_없는_역할() {
        String code = newCode();

        MvcTestResult result = create(manager, "{\"code\":\"" + code + "\",\"name\":\"" + code + "\"}");

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.permissions")
                .asArray()
                .isEmpty();
    }

    @Test
    void USER_MANAGE가_없으면_만들기_수정_삭제_모두_403() {
        Cookie operator = logins.loginAs("OPERATOR_BASIC");
        Role role = createRole("[]");

        assertThat(create(operator, "{\"code\":\"" + newCode() + "\",\"name\":\"x\"}"))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(update(operator, role.id(), "{\"version\":0,\"name\":\"y\"}"))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(delete(operator, role.id(), 0)).hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void 입력이_틀리면_400_VALIDATION_FAILED() {
        MvcTestResult lowerCode = create(manager, "{\"code\":\"abc\",\"name\":\"x\"}");
        MvcTestResult blankName = create(manager, "{\"code\":\"" + newCode() + "\",\"name\":\" \"}");
        MvcTestResult unknownPermission =
                create(manager, "{\"code\":\"" + newCode() + "\",\"name\":\"x\",\"permissions\":[\"NO_SUCH\"]}");
        MvcTestResult tooLongCode = create(manager, "{\"code\":\"" + "A".repeat(31) + "\",\"name\":\"x\"}");

        assertThat(lowerCode).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(lowerCode)
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("code");
        assertThat(blankName)
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("name");
        assertThat(unknownPermission).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(unknownPermission).bodyJson().extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
        assertThat(tooLongCode)
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("code");
    }

    @Test
    void 코드나_이름이_겹치면_400이고_삭제된_역할과도_겹치면_안_된다() {
        Role role = createRole("[]");
        Role deleted = createRole("[]");
        assertThat(delete(manager, deleted.id(), 0)).hasStatus(HttpStatus.OK);

        MvcTestResult sameCode = create(manager, "{\"code\":\"" + role.code() + "\",\"name\":\"" + newCode() + "\"}");
        MvcTestResult sameName = create(manager, "{\"code\":\"" + newCode() + "\",\"name\":\"" + role.code() + "\"}");
        MvcTestResult deletedCode =
                create(manager, "{\"code\":\"" + deleted.code() + "\",\"name\":\"" + newCode() + "\"}");
        MvcTestResult deletedName =
                create(manager, "{\"code\":\"" + newCode() + "\",\"name\":\"" + deleted.code() + "\"}");

        assertThat(sameCode).bodyJson().extractingPath("$.code").isEqualTo("ROLE_CODE_DUPLICATE");
        assertThat(sameName).bodyJson().extractingPath("$.code").isEqualTo("ROLE_NAME_DUPLICATE");
        assertThat(deletedCode).bodyJson().extractingPath("$.code").isEqualTo("ROLE_CODE_DUPLICATE");
        assertThat(deletedName).bodyJson().extractingPath("$.code").isEqualTo("ROLE_NAME_DUPLICATE");
    }

    @Test
    void 같은_코드를_동시에_만들면_하나만_201이고_나머지는_ROLE_CODE_DUPLICATE() throws Exception {
        String code = newCode();
        int threads = 4;
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger seq = new AtomicInteger();
        // 이름은 요청마다 달리 해 코드만 겹치게 한다. 이름까지 겹치면 어느 쪽이 먼저 걸리느냐에 따라 ROLE_NAME_DUPLICATE도 맞는 응답이다
        Callable<String> task = () -> {
            String name = code + "-" + seq.incrementAndGet();
            start.await();
            MvcTestResult result = create(manager, "{\"code\":\"" + code + "\",\"name\":\"" + name + "\"}");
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
        assertThat(results).filteredOn("400 ROLE_CODE_DUPLICATE"::equals).hasSize(threads - 1);
    }

    @Test
    void INV88_COST_EDIT만_있고_COST_VIEW가_없으면_만들기_수정_모두_400() {
        Role role = createRole("[]");

        MvcTestResult created =
                create(manager, "{\"code\":\"" + newCode() + "\",\"name\":\"x\",\"permissions\":[\"COST_EDIT\"]}");
        MvcTestResult updated = update(manager, role.id(), "{\"version\":0,\"permissions\":[\"COST_EDIT\"]}");

        assertThat(created).bodyJson().extractingPath("$.code").isEqualTo("ROLE_COST_EDIT_WITHOUT_VIEW");
        assertThat(updated).bodyJson().extractingPath("$.code").isEqualTo("ROLE_COST_EDIT_WITHOUT_VIEW");
        assertThat(update(manager, role.id(), "{\"version\":0,\"permissions\":[\"COST_EDIT\",\"COST_VIEW\"]}"))
                .hasStatus(HttpStatus.OK);
    }

    @Test
    void 수정은_보낸_항목만_바꾸고_빈_설명은_비우며_권한은_통째로_바꾼다() {
        Role role = createRole("[\"PARTNER_MANAGE\",\"PRODUCT_MANAGE\"]", "처음 설명");

        MvcTestResult renamed = update(manager, role.id(), "{\"version\":0,\"name\":\"" + role.code() + " 새 이름\"}");
        assertThat(renamed).hasStatus(HttpStatus.OK);
        assertThat(renamed).bodyJson().extractingPath("$.data.description").isEqualTo("처음 설명");
        assertThat(renamed)
                .bodyJson()
                .extractingPath("$.data.permissions")
                .asArray()
                .containsExactly("PARTNER_MANAGE", "PRODUCT_MANAGE");
        assertThat(renamed).bodyJson().extractingPath("$.data.version").isEqualTo(1);
        assertThat(renamed)
                .bodyJson()
                .extractingPath("$.data.updatedAt")
                .asString()
                .endsWith("+09:00");

        MvcTestResult cleared =
                update(manager, role.id(), "{\"version\":1,\"description\":\"\",\"permissions\":[\"STOCK_OPERATE\"]}");
        assertThat(cleared).hasStatus(HttpStatus.OK);
        assertThat(cleared).bodyJson().extractingPath("$.data.name").isEqualTo(role.code() + " 새 이름");
        assertThat(cleared).bodyJson().extractingPath("$.data.description").isNull();
        assertThat(cleared)
                .bodyJson()
                .extractingPath("$.data.permissions")
                .asArray()
                .containsExactly("STOCK_OPERATE");

        MvcTestResult nullKeeps = update(manager, role.id(), "{\"version\":2,\"name\":null,\"permissions\":null}");
        assertThat(nullKeeps).bodyJson().extractingPath("$.data.name").isEqualTo(role.code() + " 새 이름");
        assertThat(nullKeeps)
                .bodyJson()
                .extractingPath("$.data.permissions")
                .asArray()
                .containsExactly("STOCK_OPERATE");
    }

    @Test
    void 수정에서_이름을_비우면_400이고_다른_역할과_이름이_겹치면_ROLE_NAME_DUPLICATE() {
        Role role = createRole("[]");
        Role other = createRole("[]");

        assertThat(update(manager, role.id(), "{\"version\":0,\"name\":\"\"}"))
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("name");
        assertThat(update(manager, role.id(), "{\"version\":0,\"name\":\"" + other.code() + "\"}"))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("ROLE_NAME_DUPLICATE");
        assertThat(update(manager, role.id(), "{\"version\":0,\"name\":\"" + role.code() + "\"}"))
                .hasStatus(HttpStatus.OK);
    }

    @Test
    void version이_다르면_수정_삭제_모두_409_VERSION_CONFLICT() {
        Role role = createRole("[]");
        assertThat(update(manager, role.id(), "{\"version\":0,\"name\":\"" + newCode() + "\"}"))
                .hasStatus(HttpStatus.OK);

        assertThat(update(manager, role.id(), "{\"version\":0,\"name\":\"" + newCode() + "\"}"))
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("VERSION_CONFLICT");
        assertThat(delete(manager, role.id(), 0)).hasStatus(HttpStatus.CONFLICT);
        assertThat(update(manager, role.id(), "{\"name\":\"x\"}")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void INV88_관리자_역할은_수정도_삭제도_ROLE_LOCKED() {
        UUID admin = roleId("ADMIN");
        int version = jdbc.sql("SELECT version FROM auth.roles WHERE id = :id")
                .param("id", admin)
                .query(Integer.class)
                .single();

        assertThat(update(manager, admin, "{\"version\":" + version + ",\"permissions\":[]}"))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("ROLE_LOCKED");
        assertThat(delete(manager, admin, version))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("ROLE_LOCKED");
        assertThat(jdbc.sql("SELECT count(*) FROM auth.role_permissions WHERE role_id = :id")
                        .param("id", admin)
                        .query(Integer.class)
                        .single())
                .isEqualTo(Permission.values().length);
    }

    @Test
    void R5_역할의_권한을_바꾸면_그_역할인_사람의_다음_요청부터_적용되고_세션은_유지된다() {
        Role role = createRole("[\"PARTNER_MANAGE\"]");
        Cookie member = logins.loginAs(role.code());

        assertThat(update(manager, role.id(), "{\"version\":0,\"permissions\":[\"STOCK_OPERATE\"]}"))
                .hasStatus(HttpStatus.OK);

        MvcTestResult me = mvc.get().uri("/api/v1/user/me").cookie(member).exchange();
        assertThat(me).hasStatus(HttpStatus.OK);
        assertThat(me).bodyJson().extractingPath("$.data.permissions").asArray().containsExactly("STOCK_OPERATE");
    }

    @Test
    void 삭제하면_목록과_하나_조회에서_사라진다() {
        Role role = createRole("[\"PARTNER_MANAGE\"]");

        MvcTestResult deleted = delete(manager, role.id(), 0);

        assertThat(deleted).hasStatus(HttpStatus.OK);
        assertThat(deleted).bodyJson().extractingPath("$.code").isEqualTo("OK");
        assertThat(mvc.get().uri("/api/v1/user/role/{id}", role.id()).cookie(manager))
                .hasStatus(HttpStatus.NOT_FOUND);
        assertThat(mvc.get().uri("/api/v1/user/role").cookie(manager))
                .bodyJson()
                .extractingPath("$.data[*].code")
                .asArray()
                .doesNotContain(role.code());
        assertThat(jdbc.sql("SELECT deleted_at IS NOT NULL AND deleted_by IS NOT NULL FROM auth.roles WHERE id = :id")
                        .param("id", role.id())
                        .query(Boolean.class)
                        .single())
                .isTrue();
        assertThat(delete(manager, role.id(), 1)).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void INV88_그_역할인_계정이_있으면_ROLE_IN_USE이고_삭제된_계정만_있으면_지울_수_있다() {
        Role used = createRole("[]");
        logins.loginAs(used.code());
        Role onlyDeletedUser = createRole("[]");
        logins.loginAs(onlyDeletedUser.code());
        jdbc.sql("UPDATE auth.users SET deleted_at = now(), deleted_by = id WHERE role_id = :roleId")
                .param("roleId", onlyDeletedUser.id())
                .update();

        assertThat(delete(manager, used.id(), 0))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("ROLE_IN_USE");
        assertThat(delete(manager, onlyDeletedUser.id(), 0)).hasStatus(HttpStatus.OK);
    }

    @Test
    void 없는_역할은_수정_삭제_모두_404() {
        UUID missing = UUID.randomUUID();

        assertThat(update(manager, missing, "{\"version\":0}")).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(delete(manager, missing, 0)).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void MS10_권한을_바꾸면_변경_이력에_권한_코드_목록으로_남는다() {
        Role role = createRole("[\"STOCK_OPERATE\"]");
        assertThat(update(manager, role.id(), "{\"version\":0,\"permissions\":[\"STOCK_OPERATE\",\"AUDIT_VIEW\"]}"))
                .hasStatus(HttpStatus.OK);
        // 같은 권한을 다시 보내면 남기지 않는다.
        assertThat(update(manager, role.id(), "{\"version\":1,\"permissions\":[\"AUDIT_VIEW\",\"STOCK_OPERATE\"]}"))
                .hasStatus(HttpStatus.OK);

        Cookie auditor = logins.loginWithPermissions("AUDIT_VIEW");
        MvcTestResult history = mvc.get()
                .uri("/api/v1/admin/change-history?targetType=ROLE&targetId={id}", role.id())
                .cookie(auditor)
                .exchange();

        assertThat(history).hasStatus(HttpStatus.OK);
        assertThat(history).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(history).bodyJson().extractingPath("$.data.items[0].field").isEqualTo("permissions");
        assertThat(history)
                .bodyJson()
                .extractingPath("$.data.items[0].oldValue")
                .isEqualTo("STOCK_OPERATE");
        assertThat(history)
                .bodyJson()
                .extractingPath("$.data.items[0].newValue")
                .isEqualTo("AUDIT_VIEW,STOCK_OPERATE");
        assertThat(history)
                .bodyJson()
                .extractingPath("$.data.items[0].targetLabel")
                .isEqualTo(role.code());
    }

    private record Role(UUID id, String code) {}

    private Role createRole(String permissionsJson) {
        return createRole(permissionsJson, null);
    }

    /** 이름은 코드와 같게 만든다. */
    private Role createRole(String permissionsJson, String description) {
        String code = newCode();
        MvcTestResult result = create(
                manager,
                "{\"code\":\"" + code + "\",\"name\":\"" + code + "\","
                        + (description == null ? "" : "\"description\":\"" + description + "\",")
                        + "\"permissions\":" + permissionsJson + "}");
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return new Role(roleId(code), code);
    }

    private UUID roleId(String code) {
        return jdbc.sql("SELECT id FROM auth.roles WHERE code = :code AND deleted_at IS NULL")
                .param("code", code)
                .query(UUID.class)
                .single();
    }

    private static String newCode() {
        return "R_"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    }

    private MvcTestResult create(Cookie session, String body) {
        return mvc.post()
                .uri("/api/v1/user/role")
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private MvcTestResult update(Cookie session, UUID id, String body) {
        return mvc.patch()
                .uri("/api/v1/user/role/{id}", id)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private MvcTestResult delete(Cookie session, UUID id, int version) {
        return mvc.delete()
                .uri("/api/v1/user/role/{id}", id)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":" + version + "}")
                .exchange();
    }
}
