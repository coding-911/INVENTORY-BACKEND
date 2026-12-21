package kr.co.unipoint.asset.allocation;

import static kr.co.unipoint.asset.support.StockFixtures.newCode;
import static kr.co.unipoint.asset.support.StockFixtures.read;
import static kr.co.unipoint.asset.support.StockFixtures.today;
import static kr.co.unipoint.asset.support.TestLogins.xsrf;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import kr.co.unipoint.asset.support.StockFixtures;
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

/** 보유 재고 배정 (API 목록 "배정 …", INV-24·35·36·37·48). 조회는 로그인한 누구나, 나머지는 {@code STOCK_OPERATE}. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AllocationApiTest {

    private static final String BASE = "/api/v1/allocation";

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    StockFixtures fixtures;
    TestLogins logins;
    Cookie adjuster;
    Cookie operator;
    UUID location;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        adjuster = logins.loginWithPermissions("STOCK_ADJUST");
        operator = logins.loginWithPermissions("STOCK_OPERATE");
        location = fixtures.internalLocation();
    }

    @Test
    void INV35_수량을_배정하면_배정_가능_수량과_재고_목록의_배정_수량이_바뀐다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 10, null);
        UUID project = project("ACTIVE");

        MvcTestResult created = allocate(project, product, 4);

        assertThat(created).hasStatus(HttpStatus.CREATED);
        assertThat(created).bodyJson().extractingPath("$.data.target.type").isEqualTo("PROJECT");
        assertThat(created)
                .bodyJson()
                .extractingPath("$.data.target.project.id")
                .isEqualTo(project.toString());
        assertThat(created).bodyJson().extractingPath("$.data.sourceType").isEqualTo("STOCK");
        assertThat(created).bodyJson().extractingPath("$.data.ownerType").isEqualTo("OWN");
        assertThat(created)
                .bodyJson()
                .extractingPath("$.data.remainingQuantity")
                .isEqualTo(4);
        assertThat(created).bodyJson().extractingPath("$.data.status").isEqualTo("ACTIVE");
        assertThat(created).bodyJson().extractingPath("$.data.events[0].action").isEqualTo("ALLOCATE");

        MvcTestResult available = fixtures.get(operator, BASE + "/available?productId={id}", product);
        assertThat(available)
                .bodyJson()
                .extractingPath("$.data.availableQuantity")
                .isEqualTo(6);
        assertThat(available)
                .bodyJson()
                .extractingPath("$.data.owners[0].stockQuantity")
                .isEqualTo(10);
        assertThat(available)
                .bodyJson()
                .extractingPath("$.data.owners[0].allocatedQuantity")
                .isEqualTo(4);

        MvcTestResult stock = fixtures.get(operator, "/api/v1/inventory/stock?productId={id}&groupBy=PRODUCT", product);
        assertThat(stock)
                .bodyJson()
                .extractingPath("$.data.items[0].allocatedQuantity")
                .isEqualTo(4);
        assertThat(stock)
                .bodyJson()
                .extractingPath("$.data.items[0].allocatableQuantity")
                .isEqualTo(6);

        MvcTestResult list = fixtures.get(operator, BASE + "?productId={id}", product);
        assertThat(list).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(list).bodyJson().doesNotHavePath("$.data.items[0].events");
    }

    @Test
    void 재고_목록의_배정_가능은_배정하기와_같고_필터와_상관없다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 11, null);
        fixtures.open(adjuster, product, fixtures.internalLocation(), 4, null);
        // 대여처에 나가 있는 정상 재고(5)는 배정할 수 없다(자사 창고 정상 재고만 센다).
        lendOut(product, location, 5);
        allocate(project("ACTIVE"), product, 4);

        MvcTestResult available = fixtures.get(operator, BASE + "/available?productId={id}", product);
        assertThat(available)
                .bodyJson()
                .extractingPath("$.data.availableQuantity")
                .isEqualTo(6);
        for (String filter : List.of("", "&locationId=" + location, "&internalOnly=true")) {
            MvcTestResult stock =
                    fixtures.get(operator, "/api/v1/inventory/stock?productId={id}&groupBy=PRODUCT" + filter, product);
            assertThat(stock)
                    .bodyJson()
                    .extractingPath("$.data.items[0].allocatedQuantity")
                    .isEqualTo(4);
            assertThat(stock)
                    .bodyJson()
                    .extractingPath("$.data.items[0].allocatableQuantity")
                    .isEqualTo(6);
        }
    }

    @Test
    void INV35_배정_가능_수량을_넘으면_400_details에_남은_수량() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 10, null);
        assertThat(allocate(project("ACTIVE"), product, 4)).hasStatus(HttpStatus.CREATED);

        MvcTestResult result = allocate(project("ACTIVE"), product, 7);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("ALLOCATION_EXCEEDS_AVAILABLE");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.details.availableQuantity")
                .isEqualTo(6);
        assertThat(result).bodyJson().extractingPath("$.data.details.requested").isEqualTo(7);
    }

    @Test
    void 스탁이나_진행_중이_아닌_프로젝트에는_배정하지_않는다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 10, null);
        UUID stock = jdbc.sql("SELECT id FROM project.projects WHERE project_code = 'STOCK'")
                .query(UUID.class)
                .single();

        assertThat(allocate(stock, product, 1))
                .bodyJson()
                .extractingPath("$.data.errors[0].code")
                .isEqualTo("STOCK_PROJECT");
        assertThat(allocate(project("COMPLETED"), product, 1))
                .bodyJson()
                .extractingPath("$.data.errors[0].code")
                .isEqualTo("NOT_ACTIVE");
        assertThat(fixtures.post(operator, BASE, """
                {"projectId":"%s","productId":"%s","quantity":1}
                """.formatted(project("ACTIVE"), product)))
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("ownerType");
    }

    @Test
    void INV24_장비를_배정하면_다른_배정을_받지_않고_배정_가능_장비에서_빠진다() {
        UUID product = fixtures.product(true);
        MvcTestResult opened =
                fixtures.open(adjuster, product, location, 2, """
                [{"serialNo":"%s"},{"serialNo":"%s"}]""".formatted(newCode("SN"), newCode("SN")));
        String first = read(opened, "$.data.lines[0].equipment.id");

        MvcTestResult created = allocateEquipment(project("ACTIVE"), product, first);
        MvcTestResult again = allocateEquipment(project("ACTIVE"), product, first);

        assertThat(created).hasStatus(HttpStatus.CREATED);
        assertThat(created).bodyJson().extractingPath("$.data.equipment.id").isEqualTo(first);
        assertThat(created).bodyJson().extractingPath("$.data.quantity").isEqualTo(1);
        assertThat(again).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(again).bodyJson().extractingPath("$.code").isEqualTo("EQUIPMENT_ALREADY_ALLOCATED");
        MvcTestResult available = fixtures.get(operator, BASE + "/available?productId={id}", product);
        assertThat(available)
                .bodyJson()
                .extractingPath("$.data.availableQuantity")
                .isEqualTo(1);
        MvcTestResult candidates = fixtures.get(operator, BASE + "/available/equipment?productId={id}", product);
        assertThat(candidates).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat((String) read(candidates, "$.data.items[0].equipment.id")).isNotEqualTo(first);
    }

    @Test
    void 배정할_수_있는_장비는_페이지로_주고_시리얼_일부로_찾는다() {
        UUID product = fixtures.product(true);
        String tag = newCode("AV");
        fixtures.open(adjuster, product, location, 3, """
                [{"serialNo":"%s-A"},{"serialNo":"%s-B"},{"serialNo":"%s-C"}]""".formatted(tag, tag, tag));

        MvcTestResult page =
                fixtures.get(operator, BASE + "/available/equipment?productId={id}&page=2&size=2", product);
        assertThat(page).hasStatus(HttpStatus.OK);
        assertThat(page).bodyJson().extractingPath("$.data.totalCount").isEqualTo(3);
        assertThat(page).bodyJson().extractingPath("$.data.page").isEqualTo(2);
        assertThat(page).bodyJson().extractingPath("$.data.items.length()").isEqualTo(1);
        assertThat(page)
                .bodyJson()
                .extractingPath("$.data.items[0].equipment.serialNo")
                .isEqualTo(tag + "-C");

        MvcTestResult found = fixtures.get(
                operator, BASE + "/available/equipment?productId={id}&serialNo={s}", product, tag.toLowerCase() + "-b");
        assertThat(found).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(found)
                .bodyJson()
                .extractingPath("$.data.items[0].location.id")
                .isEqualTo(location.toString());

        assertThat(fixtures.get(operator, BASE + "/available/equipment?productId={id}&serialNo=AB", product))
                .bodyJson()
                .extractingPath("$.data.errors[0].field")
                .isEqualTo("serialNo");
        assertThat(fixtures.get(operator, BASE + "/available?productId={id}", product))
                .bodyJson()
                .doesNotHavePath("$.data.equipment");
    }

    @Test
    void INV24_같은_장비를_동시에_배정하면_한_건만_성공한다() throws Exception {
        UUID product = fixtures.product(true);
        String equipment = read(
                fixtures.open(adjuster, product, location, 1, "[{\"serialNo\":\"%s\"}]".formatted(newCode("SN"))),
                "$.data.lines[0].equipment.id");
        UUID a = project("ACTIVE");
        UUID b = project("ACTIVE");

        List<Integer> statuses = concurrently(
                () -> allocateEquipment(a, product, equipment), () -> allocateEquipment(b, product, equipment));

        assertThat(statuses).containsExactlyInAnyOrder(201, 400);
        assertThat(activeCount(product)).isEqualTo(1);
    }

    @Test
    void INV35_같은_재고를_동시에_배정하면_배정_가능_수량을_넘지_않는다() throws Exception {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 10, null);
        UUID a = project("ACTIVE");
        UUID b = project("ACTIVE");

        List<Integer> statuses = concurrently(() -> allocate(a, product, 6), () -> allocate(b, product, 6));

        assertThat(statuses).containsExactlyInAnyOrder(201, 400);
        assertThat(activeCount(product)).isEqualTo(1);
    }

    @Test
    void INV37_수량을_바꾸면_이력이_남고_version이_다르면_409() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 10, null);
        String id = read(allocate(project("ACTIVE"), product, 4), "$.data.id");

        MvcTestResult grown = change(id, 0, "\"quantity\":9,\"note\":\"늘림\",\"reason\":\"추가 수주\"");
        MvcTestResult tooMuch = change(id, 1, "\"quantity\":11");
        MvcTestResult stale = change(id, 0, "\"quantity\":3");
        MvcTestResult shrunk = change(id, 1, "\"quantity\":3");

        assertThat(grown).hasStatus(HttpStatus.OK);
        assertThat(grown).bodyJson().extractingPath("$.data.quantity").isEqualTo(9);
        assertThat(grown).bodyJson().extractingPath("$.data.note").isEqualTo("늘림");
        assertThat(tooMuch).bodyJson().extractingPath("$.code").isEqualTo("ALLOCATION_EXCEEDS_AVAILABLE");
        assertThat(stale).hasStatus(HttpStatus.CONFLICT);
        assertThat(shrunk).bodyJson().extractingPath("$.data.quantity").isEqualTo(3);
        assertThat(shrunk).bodyJson().extractingPath("$.data.events[1].action").isEqualTo("CHANGE");
        assertThat(shrunk)
                .bodyJson()
                .extractingPath("$.data.events[1].quantity")
                .isEqualTo(5);
        assertThat(shrunk).bodyJson().extractingPath("$.data.events[1].reason").isEqualTo("추가 수주");
        assertThat(shrunk)
                .bodyJson()
                .extractingPath("$.data.events[2].quantity")
                .isEqualTo(-6);
    }

    @Test
    void 일부를_옮기면_원래_배정이_줄고_전부_옮기면_해제된다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 10, null);
        UUID from = project("ACTIVE");
        UUID to = project("ACTIVE");
        String id = read(allocate(from, product, 5), "$.data.id");

        MvcTestResult partial = fixtures.post(operator, BASE + "/" + id + "/move", """
                {"projectId":"%s","quantity":2,"reason":"급한 현장","version":0}
                """.formatted(to));
        MvcTestResult rest = fixtures.post(operator, BASE + "/" + id + "/move", """
                {"projectId":"%s","version":1}
                """.formatted(to));
        MvcTestResult same =
                fixtures.post(operator, BASE + "/" + read(rest, "$.data.to.id") + "/move", """
                {"projectId":"%s","version":0}
                """.formatted(to));

        assertThat(partial).hasStatus(HttpStatus.CREATED);
        assertThat(partial).bodyJson().extractingPath("$.data.from.quantity").isEqualTo(3);
        assertThat(partial).bodyJson().extractingPath("$.data.from.status").isEqualTo("ACTIVE");
        assertThat(partial).bodyJson().extractingPath("$.data.to.quantity").isEqualTo(2);
        assertThat(partial)
                .bodyJson()
                .extractingPath("$.data.to.target.project.id")
                .isEqualTo(to.toString());
        assertThat(rest).bodyJson().extractingPath("$.data.from.status").isEqualTo("RELEASED");
        assertThat(rest)
                .bodyJson()
                .extractingPath("$.data.from.remainingQuantity")
                .isEqualTo(0);
        assertThat(rest).bodyJson().extractingPath("$.data.to.quantity").isEqualTo(3);
        // 옮김 이력은 해제·배정이 아니라 내보냄·받음으로 남고 서로 상대 배정을 가리킨다
        assertThat(partial)
                .bodyJson()
                .extractingPath("$.data.from.events[1].action")
                .isEqualTo("MOVE_OUT");
        assertThat(partial)
                .bodyJson()
                .extractingPath("$.data.from.events[1].quantity")
                .isEqualTo(2);
        assertThat(partial)
                .bodyJson()
                .extractingPath("$.data.from.events[1].reason")
                .isEqualTo("급한 현장");
        assertThat(partial)
                .bodyJson()
                .extractingPath("$.data.from.events[1].relatedAllocation.id")
                .isEqualTo(read(partial, "$.data.to.id"));
        assertThat(partial)
                .bodyJson()
                .extractingPath("$.data.from.events[1].relatedAllocation.target.project.id")
                .isEqualTo(to.toString());
        assertThat(partial)
                .bodyJson()
                .extractingPath("$.data.to.events[0].action")
                .isEqualTo("MOVE_IN");
        assertThat(partial)
                .bodyJson()
                .extractingPath("$.data.to.events[0].relatedAllocation.target.project.id")
                .isEqualTo(from.toString());
        assertThat(rest)
                .bodyJson()
                .extractingPath("$.data.from.events[2].action")
                .isEqualTo("MOVE_OUT");
        assertThat(rest).bodyJson().doesNotHavePath("$.data.from.events[0].relatedAllocation");
        assertThat(same).bodyJson().extractingPath("$.data.errors[0].code").isEqualTo("SAME_TARGET");
        // 목록에는 이력이 없어도 마지막 동작으로 옮겨서 끝난 배정을 가린다
        assertThat(fixtures.get(operator, BASE + "?projectId={id}&status=RELEASED", from))
                .bodyJson()
                .extractingPath("$.data.items[0].lastAction")
                .isEqualTo("MOVE_OUT");
        assertThat(fixtures.get(operator, BASE + "/available?productId={id}", product))
                .bodyJson()
                .extractingPath("$.data.availableQuantity")
                .isEqualTo(5);
    }

    @Test
    void 해제하면_배정_가능_수량이_돌아오고_다시_바꿀_수_없다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 10, null);
        String id = read(allocate(project("ACTIVE"), product, 4), "$.data.id");

        MvcTestResult released =
                fixtures.post(operator, BASE + "/" + id + "/release", "{\"reason\":\"취소\",\"version\":0}");
        MvcTestResult again = fixtures.post(operator, BASE + "/" + id + "/release", "{\"version\":1}");
        MvcTestResult changed = change(id, 1, "\"quantity\":2");

        assertThat(released).hasStatus(HttpStatus.OK);
        assertThat(released).bodyJson().extractingPath("$.data.status").isEqualTo("RELEASED");
        assertThat(released)
                .bodyJson()
                .extractingPath("$.data.events[1].action")
                .isEqualTo("RELEASE");
        assertThat(again).bodyJson().extractingPath("$.code").isEqualTo("ALLOCATION_STATE_INVALID");
        assertThat(changed).bodyJson().extractingPath("$.code").isEqualTo("ALLOCATION_STATE_INVALID");
        assertThat(fixtures.get(operator, BASE + "/available?productId={id}", product))
                .bodyJson()
                .extractingPath("$.data.availableQuantity")
                .isEqualTo(10);
        assertThat(fixtures.get(operator, BASE + "?productId={id}", product))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(0);
        assertThat(fixtures.get(operator, BASE + "?productId={id}&status=RELEASED", product))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(1);
    }

    @Test
    void INV48_실사_범위의_재고는_배정하지_않는다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 5, null);
        Cookie counter = logins.loginWithPermissions("STOCK_OPERATE");
        MvcTestResult prepared = fixtures.post(
                counter, "/api/v1/inventory/stock-count", """
                {"scopes":[{"locationId":"%s"}],"baseDate":"%s","assigneeId":"%s"}
                """.formatted(location, today(), logins.idOf(counter)));
        String count = read(prepared, "$.data.id");
        assertThat(fixtures.post(counter, "/api/v1/inventory/stock-count/" + count + "/start", "{\"version\":0}"))
                .hasStatus(HttpStatus.OK);

        MvcTestResult result = allocate(project("ACTIVE"), product, 1);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("STOCK_COUNT_LOCKED");
    }

    @Test
    void 변경_이력은_프로젝트로_그_프로젝트의_배정_변경만_본다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 10, null);
        UUID mine = project("ACTIVE");
        UUID other = project("ACTIVE");
        String id = read(allocate(mine, product, 2), "$.data.id");
        allocate(other, product, 1);
        Cookie auditor = logins.loginWithPermissions("AUDIT_VIEW");

        MvcTestResult changes = fixtures.get(auditor, "/api/v1/admin/change-history?projectId={id}", mine);

        assertThat(changes).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(changes)
                .bodyJson()
                .extractingPath("$.data.items[0].targetType")
                .isEqualTo("ALLOCATION");
        assertThat(changes)
                .bodyJson()
                .extractingPath("$.data.items[0].targetId")
                .isEqualTo(id);
    }

    @Test
    void 출고하면_그_프로젝트의_배정부터_소진한다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 10, null);
        UUID document = document();
        UUID line = line(document, product, 5);
        String id = read(allocate(projectOf(document), product, 3), "$.data.id");

        MvcTestResult issued = issue(document, line, 2, null);

        assertThat(issued).hasStatus(HttpStatus.CREATED);
        MvcTestResult allocation = fixtures.get(operator, BASE + "/{id}", id);
        assertThat(allocation)
                .bodyJson()
                .extractingPath("$.data.consumedQuantity")
                .isEqualTo(2);
        assertThat(allocation)
                .bodyJson()
                .extractingPath("$.data.remainingQuantity")
                .isEqualTo(1);
        assertThat(allocation).bodyJson().extractingPath("$.data.status").isEqualTo("ACTIVE");
        assertThat(allocation)
                .bodyJson()
                .extractingPath("$.data.events[1].action")
                .isEqualTo("CONSUME");
        // 처리 상세에 이 출고가 소진한 배정이 보인다
        MvcTestResult transaction = fixtures.get(
                operator, "/api/v1/inventory/stock-transaction/{id}", (String) read(issued, "$.data.transaction.id"));
        assertThat(transaction)
                .bodyJson()
                .extractingPath("$.data.allocations[0].id")
                .isEqualTo(id);
        assertThat(transaction)
                .bodyJson()
                .extractingPath("$.data.allocations[0].action")
                .isEqualTo("CONSUME");
        assertThat(transaction)
                .bodyJson()
                .extractingPath("$.data.allocations[0].quantity")
                .isEqualTo(2);
        assertThat(transaction)
                .bodyJson()
                .extractingPath("$.data.allocations[0].project.id")
                .isEqualTo(projectOf(document).toString());

        MvcTestResult rest = issue(document, line, 3, null);

        assertThat(rest).hasStatus(HttpStatus.CREATED);
        assertThat(fixtures.get(operator, BASE + "/{id}", id))
                .bodyJson()
                .extractingPath("$.data.status")
                .isEqualTo("CONSUMED");
        assertThat(fixtures.balance(product, location, "AVAILABLE")).isEqualTo(5);
    }

    @Test
    void INV35_다른_프로젝트에_배정된_재고는_출고하지_않는다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 10, null);
        assertThat(allocate(project("ACTIVE"), product, 3)).hasStatus(HttpStatus.CREATED);
        UUID document = document();
        UUID line = line(document, product, 8);

        MvcTestResult result = issue(document, line, 8, null);
        MvcTestResult fits = issue(document, line, 7, null);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("ALLOCATED_TO_OTHER_PROJECT");
        assertThat(fits).hasStatus(HttpStatus.CREATED);
    }

    @Test
    void INV24_배정된_장비는_다른_프로젝트로_출고하지_않고_자사_창고_안에서는_옮길_수_있다() {
        UUID product = fixtures.product(true);
        String equipment = read(
                fixtures.open(adjuster, product, location, 1, "[{\"serialNo\":\"%s\"}]".formatted(newCode("SN"))),
                "$.data.lines[0].equipment.id");
        assertThat(allocateEquipment(project("ACTIVE"), product, equipment)).hasStatus(HttpStatus.CREATED);
        UUID other = fixtures.internalLocation();

        MvcTestResult moved =
                fixtures.transfer(operator, today(), product, location, other, 1, "[\"%s\"]".formatted(equipment));
        UUID document = document();
        UUID line = line(document, product, 1);
        MvcTestResult issued = fixtures.post(
                operator, "/api/v1/delivery/issue", """
                {"businessDate":"%s","tradeDocumentId":"%s",
                 "lines":[{"tradeLineId":"%s","locationId":"%s","quantity":1,"equipmentIds":["%s"]}]}
                """.formatted(today(), document, line, other, equipment));

        assertThat(moved).hasStatus(HttpStatus.CREATED);
        assertThat(issued).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(issued).bodyJson().extractingPath("$.code").isEqualTo("ALLOCATED_TO_OTHER_PROJECT");
    }

    @Test
    void INV36_바로잡기로_정상_재고가_배정보다_적어지면_400_ALLOCATION_SHORTAGE() {
        UUID product = fixtures.product(false);
        String opening = read(fixtures.open(adjuster, product, location, 10, null), "$.data.id");
        assertThat(allocate(project("ACTIVE"), product, 3)).hasStatus(HttpStatus.CREATED);

        MvcTestResult tooMuch = correctOpening(opening, product, 2);
        MvcTestResult fits = correctOpening(opening, product, 3);

        assertThat(tooMuch).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(tooMuch).bodyJson().extractingPath("$.code").isEqualTo("ALLOCATION_SHORTAGE");
        assertThat(fits).hasStatus(HttpStatus.CREATED);
    }

    @Test
    void INV71_활성_배정이_있는_제품은_사용_중지하지_않는다() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 10, null);
        assertThat(allocate(project("ACTIVE"), product, 3)).hasStatus(HttpStatus.CREATED);
        Cookie master = logins.loginWithPermissions("MASTER_MANAGE");

        MvcTestResult result = fixtures.post(master, "/api/v1/product/" + product + "/deactivate", "{\"version\":0}");

        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo("PRODUCT_IN_USE");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.data.details.activeAllocations")
                .isEqualTo(1);
    }

    @Test
    void 조회는_누구나_배정은_STOCK_OPERATE() {
        UUID product = fixtures.product(false);
        fixtures.open(adjuster, product, location, 10, null);
        Cookie viewer = logins.loginWithPermissions();
        String id = read(allocate(project("ACTIVE"), product, 1), "$.data.id");

        assertThat(fixtures.get(viewer, BASE + "/{id}", id)).hasStatus(HttpStatus.OK);
        assertThat(fixtures.get(viewer, BASE + "/{id}", UUID.randomUUID())).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(fixtures.post(viewer, BASE, body(project("ACTIVE"), product, 1)))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(fixtures.post(viewer, BASE + "/" + id + "/release", "{\"version\":0}"))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    /** 승인된 대여 문서로 {@code from}에서 빌려 가는 업체의 대여처로 내보낸다(원장으로 옮긴다). */
    private void lendOut(UUID product, UUID from, int quantity) {
        UUID partner = fixtures.partner();
        UUID approver = logins.idOf(logins.loginWithPermissions("APPROVE"));
        MvcTestResult loan =
                fixtures.post(operator, "/api/v1/loan", """
                {"direction":"OUT","partnerId":"%s","settlementMethod":"RETURN_ORIGINAL","reviewerId":"%s",
                 "lines":[{"productId":"%s","quantity":%d}]}
                """.formatted(partner, approver, product, quantity));
        assertThat(loan).hasStatus(HttpStatus.CREATED);
        UUID loanId = UUID.fromString(read(loan, "$.data.id"));
        fixtures.set("loan.loan_documents", loanId, "approval_status = 'APPROVED'");
        UUID lender = jdbc.sql("""
                        INSERT INTO warehouse.locations (location_code, location_name, location_type, partner_id, created_by)
                        VALUES (:code, :code, 'LOAN_OUT', :partner, uuidv7()) RETURNING id
                        """)
                .param("code", newCode("X"))
                .param("partner", partner)
                .query(UUID.class)
                .single();
        MvcTestResult issued = fixtures.post(operator, "/api/v1/loan/" + loanId + "/issue", """
                {"businessDate":"%s","toLocationId":"%s",
                 "lines":[{"loanLineId":"%s","fromLocationId":"%s","quantity":%d,"equipmentIds":null}]}
                """.formatted(
                        today(), lender, read(loan, "$.data.lines[0].id"), from, quantity));
        assertThat(issued).hasStatus(HttpStatus.CREATED);
    }

    private MvcTestResult allocate(UUID project, UUID product, int quantity) {
        return fixtures.post(operator, BASE, body(project, product, quantity));
    }

    private static String body(UUID project, UUID product, int quantity) {
        return """
                {"projectId":"%s","productId":"%s","ownerType":"OWN","quantity":%d}
                """.formatted(project, product, quantity);
    }

    private MvcTestResult allocateEquipment(UUID project, UUID product, String equipment) {
        return fixtures.post(operator, BASE, """
                {"projectId":"%s","productId":"%s","equipmentId":"%s"}
                """.formatted(project, product, equipment));
    }

    private MvcTestResult change(String id, int version, String fields) {
        return mvc.patch()
                .uri(BASE + "/{id}", id)
                .cookie(operator)
                .with(xsrf())
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{%s,\"version\":%d}".formatted(fields, version))
                .exchange();
    }

    private MvcTestResult issue(UUID document, UUID line, int quantity, String equipmentIds) {
        return fixtures.post(operator, "/api/v1/delivery/issue", """
                {"businessDate":"%s","tradeDocumentId":"%s",
                 "lines":[{"tradeLineId":"%s","locationId":"%s","quantity":%d,"equipmentIds":%s}]}
                """.formatted(
                        today(), document, line, location, quantity, equipmentIds));
    }

    private MvcTestResult correctOpening(String opening, UUID product, int quantity) {
        return fixtures.post(adjuster, "/api/v1/inventory/opening/%s/correction".formatted(opening), """
                {"reason":"수량 잘못 넣음","businessDate":"%s","lines":[{"productId":"%s","locationId":"%s",
                 "stockCondition":"AVAILABLE","quantity":%d}]}
                """.formatted(
                        fixtures.cutover(), product, location, quantity));
    }

    private List<Integer> concurrently(Request first, Request second) throws Exception {
        CountDownLatch ready = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<Integer> a = pool.submit(() -> {
                ready.await();
                return first.send().getResponse().getStatus();
            });
            Future<Integer> b = pool.submit(() -> {
                ready.await();
                return second.send().getResponse().getStatus();
            });
            ready.countDown();
            return List.of(a.get(), b.get());
        }
    }

    @FunctionalInterface
    private interface Request {
        MvcTestResult send();
    }

    private int activeCount(UUID product) {
        return jdbc.sql("SELECT count(*) FROM allocation.allocations WHERE product_id = :p AND status = 'ACTIVE'")
                .param("p", product)
                .query(Integer.class)
                .single();
    }

    private UUID project(String status) {
        return jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, status, created_by)
                        VALUES (:code, '배정 시험', :status, uuidv7()) RETURNING id
                        """)
                .param("code", newCode("A-"))
                .param("status", status)
                .query(UUID.class)
                .single();
    }

    private UUID document() {
        return jdbc.sql("""
                        INSERT INTO project.trade_documents
                            (project_id, trade_type, partner_id, document_no, document_date, status, created_by)
                        VALUES (:project, 'SALES', :partner, :no, CURRENT_DATE, 'CONFIRMED', uuidv7()) RETURNING id
                        """)
                .param("project", project("ACTIVE"))
                .param("partner", fixtures.partner())
                .param("no", newCode("SO-"))
                .query(UUID.class)
                .single();
    }

    private UUID line(UUID document, UUID product, int quantity) {
        return jdbc.sql("""
                        INSERT INTO project.trade_lines (document_id, line_no, product_id, quantity, route, created_by)
                        VALUES (:document, 1, :product, :quantity, 'WAREHOUSE', uuidv7()) RETURNING id
                        """)
                .param("document", document)
                .param("product", product)
                .param("quantity", quantity)
                .query(UUID.class)
                .single();
    }

    private UUID projectOf(UUID document) {
        return jdbc.sql("SELECT project_id FROM project.trade_documents WHERE id = :id")
                .param("id", document)
                .query(UUID.class)
                .single();
    }
}
