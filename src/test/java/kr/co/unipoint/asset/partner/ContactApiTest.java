package kr.co.unipoint.asset.partner;

import static kr.co.unipoint.asset.support.TestLogins.xsrf;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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

/** 담당자 추가·수정·삭제 (API 목록 "담당자 추가", "담당자 수정", "담당자 삭제"). 주 담당자는 거래처마다 한 명. {@code PARTNER_MANAGE}. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ContactApiTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    TestLogins logins;
    PartnerFixtures fixtures;
    Cookie manager;
    UUID partner;

    @BeforeEach
    void setUp() {
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        fixtures = new PartnerFixtures(jdbc);
        manager = logins.loginWithPermissions("PARTNER_MANAGE");
        partner = fixtures.partner(PartnerFixtures.newTag("P"), null);
    }

    @Test
    void 주_담당자로_추가하면_기존_주_담당자가_풀린다() {
        UUID old = fixtures.contact(partner, "예전 주", true);

        MvcTestResult result =
                add(partner, "{\"name\":\"새 주\",\"department\":\"구매\",\"position\":\"\",\"isPrimary\":true}");

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.name").isEqualTo("새 주");
        assertThat(result).bodyJson().extractingPath("$.data.position").isNull();
        assertThat(result).bodyJson().extractingPath("$.data.isPrimary").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.data.version").isEqualTo(0);
        assertThat(fixtures.primaryCount(partner)).isEqualTo(1);
        assertThat(jdbc.sql("SELECT version FROM partner.contacts WHERE id = :id")
                        .param("id", old)
                        .query(Integer.class)
                        .single())
                .isEqualTo(1);
    }

    @Test
    void 주_담당자_여부가_없으면_false로_추가한다_거래처가_없거나_삭제됐으면_404() {
        fixtures.contact(partner, "주", true);
        UUID deleted = fixtures.partner(PartnerFixtures.newTag("X"), null);
        fixtures.set("partners", deleted, "deleted_at = now(), deleted_by = uuidv7()");

        assertThat(add(partner, "{\"name\":\"부\"}"))
                .bodyJson()
                .extractingPath("$.data.isPrimary")
                .isEqualTo(false);
        assertThat(fixtures.primaryCount(partner)).isEqualTo(1);
        assertThat(add(deleted, "{\"name\":\"부\"}")).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(add(UUID.randomUUID(), "{\"name\":\"부\"}")).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(add(partner, "{\"name\":\" \"}")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void 보낸_항목만_바꾸고_주_담당자로_바꾸면_기존_주_담당자가_풀린다_version이_다르면_409() {
        fixtures.contact(partner, "예전 주", true);
        UUID id = fixtures.contact(partner, "부", false);
        fixtures.set("contacts", id, "email = 'a@b.c'");

        MvcTestResult result = patch(id, "{\"version\":0,\"phone\":\"010\",\"email\":\"\",\"isPrimary\":true}");

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data.name").isEqualTo("부");
        assertThat(result).bodyJson().extractingPath("$.data.phone").isEqualTo("010");
        assertThat(result).bodyJson().extractingPath("$.data.email").isNull();
        assertThat(result).bodyJson().extractingPath("$.data.isPrimary").isEqualTo(true);
        assertThat(fixtures.primaryCount(partner)).isEqualTo(1);
        assertThat(patch(id, "{\"version\":0,\"name\":\"늦음\"}")).hasStatus(HttpStatus.CONFLICT);
        assertThat(patch(id, "{\"version\":1,\"isPrimary\":true}")).hasStatus(HttpStatus.OK);
        assertThat(patch(UUID.randomUUID(), "{\"version\":0}")).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void 이메일은_아이디_골뱅이_도메인_점_끝_형식만_받는다_비우는_것은_된다() {
        for (String email : List.of("kim@vertiv.com", "kim.lee@vertiv.co.kr", "", " ")) {
            assertThat(add(partner, "{\"name\":\"a\",\"email\":\"" + email + "\"}"))
                    .as(email)
                    .hasStatus(HttpStatus.CREATED);
        }
        for (String email : List.of(
                "kim",
                "kim@vertiv",
                "@vertiv.com",
                "kim@.com",
                "kim@vertiv.",
                "kim@@vertiv.com",
                "kim@vertiv..com",
                "kim lee@vertiv.com")) {
            MvcTestResult result = add(partner, "{\"name\":\"a\",\"email\":\"" + email + "\"}");

            assertThat(result).as(email).hasStatus(HttpStatus.BAD_REQUEST);
            assertThat(result)
                    .bodyJson()
                    .extractingPath("$.data.errors[0].field")
                    .isEqualTo("email");
        }
        UUID id = fixtures.contact(partner, "고침", false);
        assertThat(patch(id, "{\"version\":0,\"email\":\"kim@vertiv\"}")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void 주_담당자로_동시에_추가해도_주_담당자는_한_명() throws Exception {
        int threads = 4;
        CountDownLatch start = new CountDownLatch(1);
        Callable<Integer> task = () -> {
            start.await();
            return add(partner, "{\"name\":\"동시\",\"isPrimary\":true}")
                    .getResponse()
                    .getStatus();
        };
        List<Integer> statuses = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(task));
            }
            start.countDown();
            for (Future<Integer> future : futures) {
                statuses.add(future.get());
            }
        }

        assertThat(statuses).containsOnly(201);
        assertThat(fixtures.primaryCount(partner)).isEqualTo(1);
    }

    @Test
    void 삭제하면_상세에서_빠지고_다시_지우면_404() {
        UUID id = fixtures.contact(partner, "지울 담당", true);

        assertThat(delete(id, 0)).hasStatus(HttpStatus.OK);

        MvcTestResult detail =
                mvc.get().uri("/api/v1/partner/{id}", partner).cookie(manager).exchange();
        assertThat(detail)
                .bodyJson()
                .extractingPath("$.data.contacts")
                .asArray()
                .isEmpty();
        assertThat(detail).bodyJson().extractingPath("$.data.primaryContact").isNull();
        assertThat(delete(id, 0)).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void PARTNER_MANAGE가_없으면_추가_수정_삭제는_403() {
        Cookie other = logins.loginWithPermissions("PRODUCT_MANAGE");
        UUID id = fixtures.contact(partner, "막힘", false);

        assertThat(send(mvc.post().uri("/api/v1/partner/{id}/contact", partner), other, "{\"name\":\"a\"}"))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(send(mvc.patch().uri("/api/v1/partner/contact/{id}", id), other, "{\"version\":0}"))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(send(mvc.delete().uri("/api/v1/partner/contact/{id}", id), other, "{\"version\":0}"))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    private MvcTestResult add(UUID partnerId, String body) {
        return send(mvc.post().uri("/api/v1/partner/{id}/contact", partnerId), manager, body);
    }

    private MvcTestResult patch(UUID id, String body) {
        return send(mvc.patch().uri("/api/v1/partner/contact/{id}", id), manager, body);
    }

    private MvcTestResult delete(UUID id, int version) {
        return send(mvc.delete().uri("/api/v1/partner/contact/{id}", id), manager, "{\"version\":" + version + "}");
    }

    private MvcTestResult send(MockMvcTester.MockMvcRequestBuilder request, Cookie session, String body) {
        return request.cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }
}
