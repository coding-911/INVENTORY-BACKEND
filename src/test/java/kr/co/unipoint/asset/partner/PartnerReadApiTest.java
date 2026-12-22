package kr.co.unipoint.asset.partner;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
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

/** 거래처 목록·상세 (API 목록 "거래처 목록", "거래처 상세"). 로그인한 누구나. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PartnerReadApiTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    PartnerFixtures fixtures;
    Cookie anyone;

    @BeforeEach
    void setUp() {
        fixtures = new PartnerFixtures(jdbc);
        anyone = new TestLogins(mvc, jdbc, passwordEncoder).loginWithPermissions();
    }

    @Test
    void 목록은_이름순이고_구분_사용_여부로_필터하며_삭제된_거래처와_담당자_전부는_빼고_주_담당자만_넣는다() {
        String tag = PartnerFixtures.newTag("T");
        UUID customer = fixtures.partner(tag + " 가", null, "CUSTOMER");
        fixtures.contact(customer, "부 담당", false);
        fixtures.contact(customer, "주 담당", true);
        UUID both = fixtures.partner(tag + " 나", null, "SUPPLIER", "CUSTOMER");
        fixtures.set("partners", both, "is_active = false");
        fixtures.partner(tag + " 다", null);
        fixtures.set(
                "partners",
                fixtures.partner(tag + " 라", null, "CUSTOMER"),
                "deleted_at = now(), deleted_by = uuidv7()");

        MvcTestResult all = list("keyword=" + tag);
        MvcTestResult customers = list("keyword=" + tag + "&role=CUSTOMER");
        MvcTestResult activeCustomers = list("keyword=" + tag + "&role=CUSTOMER&isActive=true");

        assertThat(all).hasStatus(HttpStatus.OK);
        assertThat(all).bodyJson().extractingPath("$.data.totalCount").isEqualTo(3);
        assertThat(all).bodyJson().extractingPath("$.data.items[0].partnerName").isEqualTo(tag + " 가");
        assertThat(all)
                .bodyJson()
                .extractingPath("$.data.items[0].primaryContact.name")
                .isEqualTo("주 담당");
        assertThat(all)
                .bodyJson()
                .extractingPath("$.data.items[0].primaryContact.isPrimary")
                .isEqualTo(true);
        assertThat(all).bodyJson().doesNotHavePath("$.data.items[0].contacts");
        assertThat(all)
                .bodyJson()
                .extractingPath("$.data.items[1].roles")
                .asArray()
                .containsExactly("CUSTOMER", "SUPPLIER");
        assertThat(all)
                .bodyJson()
                .extractingPath("$.data.items[2].primaryContact")
                .isNull();
        assertThat(customers).bodyJson().extractingPath("$.data.totalCount").isEqualTo(2);
        assertThat(activeCustomers)
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(1);
    }

    @Test
    void 사업자등록번호로도_찾는다_하이픈을_넣어_찾아도_된다_정렬할_수_없는_항목이면_400() {
        String no = PartnerFixtures.newBizNo();
        fixtures.partner("번호 찾기", no);

        assertThat(list("keyword=" + no.substring(3)))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(1);
        assertThat(list("keyword=" + PartnerFixtures.hyphenated(no)))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(1);
        assertThat(list("sort=phone,asc")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(list("role=REPAIR")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void MS8_상세는_처리_기록이_있는지_알려_준다() {
        UUID fresh = fixtures.partner(PartnerFixtures.newTag("H"), null);
        UUID used = fixtures.partner(PartnerFixtures.newTag("H"), null);
        jdbc.sql("""
                        INSERT INTO inventory.stock_transactions
                            (transaction_no, transaction_type, business_date, request_id, counterparty_partner_id, created_by)
                        VALUES (:no, 'RECEIPT', current_date, :no, :partner, uuidv7())
                        """)
                .param("no", PartnerFixtures.newTag("MS8"))
                .param("partner", used)
                .update();

        assertThat(get(fresh)).bodyJson().extractingPath("$.data.hasHistory").isEqualTo(false);
        assertThat(get(used)).bodyJson().extractingPath("$.data.hasHistory").isEqualTo(true);
    }

    @Test
    void 상세는_삭제된_담당자를_빼고_주_담당자부터_준다_삭제된_거래처는_404() {
        UUID id = fixtures.partner(PartnerFixtures.newTag("D"), null);
        fixtures.contact(id, "부 담당", false);
        fixtures.set("contacts", fixtures.contact(id, "지운 담당", false), "deleted_at = now(), deleted_by = uuidv7()");
        fixtures.contact(id, "주 담당", true);
        UUID deleted = fixtures.partner(PartnerFixtures.newTag("X"), null);
        fixtures.set("partners", deleted, "deleted_at = now(), deleted_by = uuidv7()");

        MvcTestResult result = get(id);

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.contacts")
                .asArray()
                .hasSize(2);
        assertThat(result).bodyJson().extractingPath("$.data.contacts[0].name").isEqualTo("주 담당");
        assertThat(result).bodyJson().extractingPath("$.data.contacts[1].name").isEqualTo("부 담당");
        assertThat(get(deleted)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(get(UUID.randomUUID())).hasStatus(HttpStatus.NOT_FOUND);
    }

    private MvcTestResult list(String query) {
        return mvc.get().uri("/api/v1/partner?" + query).cookie(anyone).exchange();
    }

    private MvcTestResult get(UUID id) {
        return mvc.get().uri("/api/v1/partner/{id}", id).cookie(anyone).exchange();
    }
}
