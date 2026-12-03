package kr.co.unipoint.asset.partner;

import static kr.co.unipoint.asset.support.TestLogins.xsrf;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import kr.co.unipoint.asset.partner.api.PartnerUsage;
import kr.co.unipoint.asset.support.TestLogins;
import kr.co.unipoint.asset.support.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** 거래처 등록·수정·삭제 (API 목록 "거래처 등록", "거래처 수정", "거래처 삭제", API 명세서 1.9). {@code PARTNER_MANAGE}. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, PartnerWriteApiTest.History.class})
class PartnerWriteApiTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    TestLogins logins;
    PartnerFixtures fixtures;
    Cookie manager;

    @BeforeEach
    void setUp() {
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        fixtures = new PartnerFixtures(jdbc);
        manager = logins.loginWithPermissions("PARTNER_MANAGE");
    }

    @Test
    void 구분과_담당자를_함께_등록한다_빈_선택_항목은_값_없음() {
        String no = PartnerFixtures.newBizNo();

        MvcTestResult result = post(manager, "/api/v1/partner", """
                {"partnerName":"버티브코리아","businessRegNo":"%s","address":" ","roles":["SUPPLIER","CUSTOMER"],
                 "contacts":[{"name":"김부","email":""},{"name":"이주","phone":"010","isPrimary":true}]}
                """.formatted(no));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.businessRegNo").isEqualTo(no);
        assertThat(result).bodyJson().extractingPath("$.data.address").isNull();
        assertThat(result).bodyJson().extractingPath("$.data.isActive").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.data.roles").asArray().containsExactly("CUSTOMER", "SUPPLIER");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.primaryContact.name")
                .isEqualTo("이주");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.contacts")
                .asArray()
                .hasSize(2);
        assertThat(result).bodyJson().extractingPath("$.data.contacts[1].email").isNull();
    }

    @Test
    void 하이픈을_넣어_보내도_숫자만_저장하고_다른_형식의_같은_번호도_겹침이다() {
        String no = PartnerFixtures.newBizNo();

        MvcTestResult created = post(manager, "/api/v1/partner", body("하이픈", PartnerFixtures.hyphenated(no)));
        MvcTestResult again = post(manager, "/api/v1/partner", body("숫자만", no));

        assertThat(created).hasStatus(HttpStatus.CREATED);
        assertThat(created).bodyJson().extractingPath("$.data.businessRegNo").isEqualTo(no);
        assertThat(again).bodyJson().extractingPath("$.code").isEqualTo("PARTNER_BIZ_NO_DUPLICATE");
    }

    @Test
    void 구분_담당자_없이도_등록한다() {
        MvcTestResult result = post(manager, "/api/v1/partner", "{\"partnerName\":\"수리처\"}");

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.data.roles").asArray().isEmpty();
        assertThat(result).bodyJson().extractingPath("$.data.businessRegNo").isNull();
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.contacts")
                .asArray()
                .isEmpty();
    }

    @Test
    void 삭제된_거래처의_사업자등록번호와도_겹치면_400_PARTNER_BIZ_NO_DUPLICATE_details에_기존_거래처() {
        String live = PartnerFixtures.newBizNo();
        String deleted = PartnerFixtures.newBizNo();
        UUID liveId = fixtures.partner("있는 곳", live);
        fixtures.set("partners", fixtures.partner("지운 곳", deleted), "deleted_at = now(), deleted_by = uuidv7()");

        MvcTestResult first = post(manager, "/api/v1/partner", body("새 곳", live));
        MvcTestResult second = post(manager, "/api/v1/partner", body("새 곳", deleted));

        assertThat(first).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(first).bodyJson().extractingPath("$.code").isEqualTo("PARTNER_BIZ_NO_DUPLICATE");
        assertThat(first).bodyJson().extractingPath("$.data.details.id").isEqualTo(liveId.toString());
        assertThat(first)
                .bodyJson()
                .extractingPath("$.data.details.partnerName")
                .isEqualTo("있는 곳");
        assertThat(second).bodyJson().extractingPath("$.code").isEqualTo("PARTNER_BIZ_NO_DUPLICATE");
    }

    @Test
    void 같은_번호로_동시에_등록하면_하나만_201() throws Exception {
        String no = PartnerFixtures.newBizNo();
        int threads = 4;
        CountDownLatch start = new CountDownLatch(1);
        Callable<Integer> task = () -> {
            start.await();
            return post(manager, "/api/v1/partner", body("동시", no))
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

        assertThat(statuses).filteredOn(status -> status == 201).hasSize(1);
        assertThat(statuses).filteredOn(status -> status == 400).hasSize(threads - 1);
    }

    @Test
    void 필수_항목이_비었거나_길거나_번호가_10자리가_아니거나_주_담당자가_둘이거나_없는_구분이면_400_VALIDATION_FAILED() {
        List<String> bodies = List.of(
                "{\"partnerName\":\" \"}",
                "{\"partnerName\":\"" + "가".repeat(201) + "\"}",
                "{\"partnerName\":\"p\",\"businessRegNo\":\"123456789\"}",
                "{\"partnerName\":\"p\",\"businessRegNo\":\"12345678901\"}",
                "{\"partnerName\":\"p\",\"businessRegNo\":\"123-456-7890\"}",
                "{\"partnerName\":\"p\",\"businessRegNo\":\"12A-45-67890\"}",
                "{\"partnerName\":\"p\",\"contacts\":[{\"name\":\"\"}]}",
                "{\"partnerName\":\"p\",\"contacts\":[{\"name\":\"a\",\"isPrimary\":true},{\"name\":\"b\",\"isPrimary\":true}]}",
                "{\"partnerName\":\"p\",\"roles\":[\"REPAIR\"]}");

        for (String body : bodies) {
            MvcTestResult result = post(manager, "/api/v1/partner", body);

            assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
            assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
        }
    }

    @Test
    void 보낸_항목만_바꾸고_구분은_통째로_바꾸며_사용_중지할_수_있다() {
        String no = PartnerFixtures.newBizNo();
        UUID id = fixtures.partner("원래 이름", no, "CUSTOMER", "SUPPLIER");
        fixtures.set("partners", id, "phone = '02-000'");

        MvcTestResult result =
                patch(manager, id, "{\"version\":0,\"phone\":\"\",\"roles\":[\"SUPPLIER\"],\"isActive\":false}");

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result).bodyJson().extractingPath("$.data.partnerName").isEqualTo("원래 이름");
        assertThat(result).bodyJson().extractingPath("$.data.businessRegNo").isEqualTo(no);
        assertThat(result).bodyJson().extractingPath("$.data.phone").isNull();
        assertThat(result).bodyJson().extractingPath("$.data.roles").asArray().containsExactly("SUPPLIER");
        assertThat(result).bodyJson().extractingPath("$.data.isActive").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.data.version").isEqualTo(1);
        assertThat(patch(manager, id, "{\"version\":1,\"roles\":[]}"))
                .bodyJson()
                .extractingPath("$.data.roles")
                .asArray()
                .isEmpty();
    }

    @Test
    void 수정에서_다른_거래처의_번호면_PARTNER_BIZ_NO_DUPLICATE_자기_번호는_그대로_통과_version이_다르면_409() {
        String mine = PartnerFixtures.newBizNo();
        String other = PartnerFixtures.newBizNo();
        UUID id = fixtures.partner("내 곳", mine);
        fixtures.partner("남의 곳", other);

        assertThat(patch(manager, id, "{\"version\":0,\"businessRegNo\":\"" + other + "\"}"))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("PARTNER_BIZ_NO_DUPLICATE");
        assertThat(patch(manager, id, "{\"version\":0,\"businessRegNo\":\"" + mine + "\"}"))
                .hasStatus(HttpStatus.OK);
        assertThat(patch(manager, id, "{\"version\":0,\"partnerName\":\"늦음\"}")).hasStatus(HttpStatus.CONFLICT);
        assertThat(patch(manager, id, "{\"version\":1,\"partnerName\":\"\"}")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void 이력이_없으면_담당자와_함께_소프트_삭제하고_번호는_다시_쓰지_못한다() {
        String no = PartnerFixtures.newBizNo();
        UUID id = fixtures.partner("지울 곳", no);
        UUID contact = fixtures.contact(id, "담당", true);

        assertThat(delete(manager, id, 0)).hasStatus(HttpStatus.OK);

        assertThat(mvc.get().uri("/api/v1/partner/{id}", id).cookie(manager).exchange())
                .hasStatus(HttpStatus.NOT_FOUND);
        assertThat(jdbc.sql("SELECT deleted_at IS NOT NULL FROM partner.contacts WHERE id = :id")
                        .param("id", contact)
                        .query(Boolean.class)
                        .single())
                .isTrue();
        assertThat(post(manager, "/api/v1/partner", body("다시", no)))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("PARTNER_BIZ_NO_DUPLICATE");
    }

    @Test
    void 이력이_있으면_400_PARTNER_HAS_HISTORY_version이_다르면_409_없으면_404() {
        UUID id = fixtures.partner("쓰인 곳", null);
        History.PARTNERS.add(id);

        MvcTestResult result = delete(manager, id, 0);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("PARTNER_HAS_HISTORY");
        assertThat(delete(manager, id, 3)).hasStatus(HttpStatus.CONFLICT);
        assertThat(delete(manager, UUID.randomUUID(), 0)).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void PARTNER_MANAGE가_없으면_등록_수정_삭제는_403_조회는_된다() {
        Cookie other = logins.loginWithPermissions("PRODUCT_MANAGE", "MASTER_MANAGE");
        UUID id = fixtures.partner("막힘", null);

        assertThat(post(other, "/api/v1/partner", body("새 곳", null))).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(patch(other, id, "{\"version\":0,\"partnerName\":\"바꿈\"}")).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(delete(other, id, 0)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.get().uri("/api/v1/partner/{id}", id).cookie(other).exchange())
                .hasStatus(HttpStatus.OK);
    }

    /** 거래처를 가리키는 모듈(위치·거래 문서 등)이 아직 없어서, 정해 둔 거래처에 이력이 있는 것처럼 답하는 구현을 넣는다. */
    @TestConfiguration
    static class History implements PartnerUsage {

        static final Set<UUID> PARTNERS = ConcurrentHashMap.newKeySet();

        @Override
        public boolean hasHistory(UUID partnerId) {
            return PARTNERS.contains(partnerId);
        }
    }

    private static String body(String name, String businessRegNo) {
        return businessRegNo == null
                ? "{\"partnerName\":\"" + name + "\"}"
                : "{\"partnerName\":\"" + name + "\",\"businessRegNo\":\"" + businessRegNo + "\"}";
    }

    private MvcTestResult post(Cookie session, String uri, String body) {
        return mvc.post()
                .uri(uri)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private MvcTestResult patch(Cookie session, UUID id, String body) {
        return mvc.patch()
                .uri("/api/v1/partner/{id}", id)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private MvcTestResult delete(Cookie session, UUID id, int version) {
        return mvc.delete()
                .uri("/api/v1/partner/{id}", id)
                .cookie(session)
                .with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":" + version + "}")
                .exchange();
    }
}
