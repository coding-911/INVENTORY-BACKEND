package kr.co.unipoint.asset.importing;

import static kr.co.unipoint.asset.support.TestLogins.xsrf;
import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** 증빙 첨부 올리기·목록 (API 목록 "첨부 파일 올리기·목록", #104·#77, INV-86). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AttachmentApiTest {

    private static final String ATTACHMENTS = "/api/v1/importing/attachment";
    private static final Path ROOT = Path.of("build/test-attachments");

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    StockFixtures fixtures;
    TestLogins logins;
    Cookie editor;
    UUID document;

    @BeforeEach
    void setUp() {
        fixtures = new StockFixtures(jdbc, mvc);
        logins = new TestLogins(mvc, jdbc, passwordEncoder);
        editor = logins.loginWithPermissions("DOCUMENT_MANAGE", "COST_VIEW");
        document = document();
    }

    @Test
    void 올린_첨부는_목록에_보이고_열기_가능_여부는_COST_VIEW로_정한다() throws Exception {
        byte[] content = pdf();
        MvcTestResult created = upload(editor, UUID.randomUUID(), file("견적서.pdf", content), document, "메모", null);
        assertThat(created).hasStatus(HttpStatus.CREATED);
        assertThat(created).bodyJson().extractingPath("$.data.contentType").isEqualTo("application/pdf");
        assertThat(created).bodyJson().extractingPath("$.data.originalName").isEqualTo("견적서.pdf");
        assertThat(created).bodyJson().extractingPath("$.data.sizeBytes").isEqualTo(content.length);
        assertThat(created).bodyJson().extractingPath("$.data.note").isEqualTo("메모");
        assertThat(created).bodyJson().extractingPath("$.data.canOpen").isEqualTo(true);
        assertThat(created).bodyJson().extractingPath("$.data.target.type").isEqualTo("TRADE_DOCUMENT");
        assertThat(created)
                .bodyJson()
                .extractingPath("$.data.target.label")
                .asString()
                .startsWith(documentNo(document) + " · ");
        assertThat(created).bodyJson().doesNotHavePath("$.data.storageKey");
        assertThat(created).bodyJson().doesNotHavePath("$.data.contentHash");

        UUID id = UUID.fromString(id(created));
        String key = jdbc.sql("SELECT storage_key FROM importing.files WHERE id = :id")
                .param("id", id)
                .query(String.class)
                .single();
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Seoul"));
        assertThat(key)
                .isEqualTo("trade-document/%d/%02d/%s.pdf".formatted(today.getYear(), today.getMonthValue(), id));
        assertThat(Files.readAllBytes(ROOT.resolve(key))).isEqualTo(content);

        Cookie viewer = logins.loginWithPermissions();
        MvcTestResult list = fixtures.get(viewer, ATTACHMENTS + "?targetType=TRADE_DOCUMENT&targetId={id}", document);
        assertThat(list).hasStatus(HttpStatus.OK);
        assertThat(list).bodyJson().extractingPath("$.data.totalCount").isEqualTo(1);
        assertThat(list).bodyJson().extractingPath("$.data.items[0].id").isEqualTo(id.toString());
        assertThat(list).bodyJson().extractingPath("$.data.items[0].canOpen").isEqualTo(false);
        assertThat(list)
                .bodyJson()
                .extractingPath("$.data.items[0].uploadedBy.name")
                .isNotNull();
    }

    @Test
    void 첨부_목록은_올린_순서로_페이지를_나눈다() {
        String first = id(upload(editor, UUID.randomUUID(), file("1.pdf", pdf()), document, null, null));
        String second = id(upload(editor, UUID.randomUUID(), file("2.png", png()), document, null, null));
        String third = id(upload(editor, UUID.randomUUID(), file("3.jpg", jpeg()), document, null, null));

        MvcTestResult page2 =
                fixtures.get(editor, ATTACHMENTS + "?targetType=TRADE_DOCUMENT&targetId={id}&page=2&size=2", document);
        assertThat(page2).hasStatus(HttpStatus.OK);
        assertThat(page2).bodyJson().extractingPath("$.data.totalCount").isEqualTo(3);
        assertThat(page2).bodyJson().extractingPath("$.data.page").isEqualTo(2);
        assertThat(page2).bodyJson().extractingPath("$.data.items.length()").isEqualTo(1);
        assertThat(page2).bodyJson().extractingPath("$.data.items[0].id").isEqualTo(third);

        MvcTestResult page1 =
                fixtures.get(editor, ATTACHMENTS + "?targetType=TRADE_DOCUMENT&targetId={id}&size=2", document);
        assertThat(page1).bodyJson().extractingPath("$.data.items[0].id").isEqualTo(first);
        assertThat(page1).bodyJson().extractingPath("$.data.items[1].id").isEqualTo(second);
    }

    @Test
    void 올리기는_DOCUMENT_MANAGE이고_없거나_삭제된_문서는_404() {
        Cookie viewer = logins.loginWithPermissions("COST_VIEW");
        assertThat(upload(viewer, UUID.randomUUID(), file("a.pdf", pdf()), document, null, null))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(upload(editor, UUID.randomUUID(), file("a.pdf", pdf()), UUID.randomUUID(), null, null))
                .hasStatus(HttpStatus.NOT_FOUND);

        UUID deleted = document();
        jdbc.sql("UPDATE project.trade_documents SET deleted_at = now(), deleted_by = uuidv7() WHERE id = :id")
                .param("id", deleted)
                .update();
        assertThat(upload(editor, UUID.randomUUID(), file("a.pdf", pdf()), deleted, null, null))
                .hasStatus(HttpStatus.NOT_FOUND);
        assertThat(fixtures.get(editor, ATTACHMENTS + "?targetType=TRADE_DOCUMENT&targetId={id}", deleted))
                .hasStatus(HttpStatus.NOT_FOUND);
        assertThat(fixtures.get(editor, ATTACHMENTS + "?targetType=TRADE_DOCUMENT"))
                .bodyJson()
                .extractingPath("$.code")
                .isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void 형식은_확장자와_내용이_함께_맞아야_하고_크기는_1바이트에서_20MB() {
        assertThat(code(upload(editor, UUID.randomUUID(), file("a.pdf", new byte[0]), document, null, null)))
                .isEqualTo("FILE_EMPTY");
        assertThat(code(upload(editor, UUID.randomUUID(), file("a.pdf", png()), document, null, null)))
                .isEqualTo("FILE_TYPE_NOT_ALLOWED");
        assertThat(code(upload(editor, UUID.randomUUID(), file("a.gif", "GIF89a".getBytes()), document, null, null)))
                .isEqualTo("FILE_TYPE_NOT_ALLOWED");
        assertThat(code(upload(editor, UUID.randomUUID(), file("noext", pdf()), document, null, null)))
                .isEqualTo("FILE_TYPE_NOT_ALLOWED");

        byte[] large = Arrays.copyOf(pdf(), 20 * 1024 * 1024 + 1);
        MvcTestResult tooLarge = upload(editor, UUID.randomUUID(), file("a.pdf", large), document, null, null);
        assertThat(code(tooLarge)).isEqualTo("FILE_TOO_LARGE");
        assertThat(tooLarge)
                .bodyJson()
                .extractingPath("$.data.details.maxBytes")
                .isEqualTo(20971520);

        MvcTestResult jpeg = upload(editor, UUID.randomUUID(), file("사진.JPEG", jpeg()), document, null, null);
        assertThat(jpeg).hasStatus(HttpStatus.CREATED);
        assertThat(jpeg).bodyJson().extractingPath("$.data.contentType").isEqualTo("image/jpeg");
        assertThat(jdbc.sql("SELECT storage_key FROM importing.files WHERE id = :id")
                        .param("id", UUID.fromString(id(jpeg)))
                        .query(String.class)
                        .single())
                .endsWith(".jpg");
        assertThat(upload(editor, UUID.randomUUID(), file("도면.png", png()), document, null, null))
                .hasStatus(HttpStatus.CREATED);
    }

    @Test
    void 파일_이름은_경로를_떼고_300자까지_메모는_1000자까지() {
        MvcTestResult withPath =
                upload(editor, UUID.randomUUID(), file("C:\\fakepath\\..\\견적서.pdf", pdf()), document, null, null);
        assertThat(withPath).hasStatus(HttpStatus.CREATED);
        assertThat(withPath).bodyJson().extractingPath("$.data.originalName").isEqualTo("견적서.pdf");
        assertThat(upload(editor, UUID.randomUUID(), file("../../a.pdf", pdf()), document, null, null))
                .bodyJson()
                .extractingPath("$.data.originalName")
                .isEqualTo("a.pdf");

        String name300 = "가".repeat(296) + ".pdf";
        assertThat(upload(editor, UUID.randomUUID(), file(name300, pdf()), document, null, null))
                .hasStatus(HttpStatus.CREATED);
        MvcTestResult name301 = upload(editor, UUID.randomUUID(), file("가" + name300, pdf()), document, null, null);
        assertThat(code(name301)).isEqualTo("VALIDATION_FAILED");
        assertThat(name301).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("file");

        MvcTestResult longNote =
                upload(editor, UUID.randomUUID(), file("n.pdf", pdf()), document, "메".repeat(1001), null);
        assertThat(code(longNote)).isEqualTo("VALIDATION_FAILED");
        assertThat(longNote).bodyJson().extractingPath("$.data.errors[0].field").isEqualTo("note");
        assertThat(upload(editor, UUID.randomUUID(), file("n.pdf", pdf()), document, "메".repeat(1000), null))
                .hasStatus(HttpStatus.CREATED);
    }

    @Test
    void 열기는_COST_VIEW나_올린_본인만이고_파일을_보안_헤더와_함께_보낸다() throws Exception {
        byte[] content = pdf();
        UUID id =
                UUID.fromString(id(upload(editor, UUID.randomUUID(), file("견적 서.pdf", content), document, null, null)));

        MvcTestResult inline = content(editor, id, null);
        assertThat(inline).hasStatus(HttpStatus.OK);
        assertThat(inline.getResponse().getContentAsByteArray()).isEqualTo(content);
        assertThat(inline).hasHeader("Content-Type", "application/pdf");
        assertThat(inline.getResponse().getHeader("Content-Disposition"))
                .startsWith("inline;")
                .contains("filename*=UTF-8''%EA%B2%AC%EC%A0%81%20%EC%84%9C.pdf");
        assertThat(inline).hasHeader("X-Content-Type-Options", "nosniff");
        assertThat(inline).hasHeader("Cache-Control", "private, no-store");
        assertThat(inline)
                .hasHeader("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; sandbox");

        assertThat(content(editor, id, "attachment").getResponse().getHeader("Content-Disposition"))
                .startsWith("attachment;");
        assertThat(code(content(editor, id, "other"))).isEqualTo("VALIDATION_FAILED");

        // COST_VIEW가 없으면 자기가 올린 첨부만 연다(INV-86).
        Cookie uploaderWithoutCost = logins.loginWithPermissions("DOCUMENT_MANAGE");
        assertThat(content(uploaderWithoutCost, id, null)).hasStatus(HttpStatus.FORBIDDEN);
        MvcTestResult own =
                upload(uploaderWithoutCost, UUID.randomUUID(), file("내 것.pdf", pdf()), document, null, null);
        assertThat(own).bodyJson().extractingPath("$.data.canOpen").isEqualTo(true);
        assertThat(content(uploaderWithoutCost, UUID.fromString(id(own)), null)).hasStatus(HttpStatus.OK);
        MvcTestResult list =
                fixtures.get(uploaderWithoutCost, ATTACHMENTS + "?targetType=TRADE_DOCUMENT&targetId={id}", document);
        assertThat(list).bodyJson().extractingPath("$.data.items[0].canOpen").isEqualTo(false);
        assertThat(list).bodyJson().extractingPath("$.data.items[1].canOpen").isEqualTo(true);
        assertThat(content(editor, UUID.randomUUID(), null)).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void 떼면_목록에서_빠지고_열_수_없으며_파일은_디스크에_남는다() throws Exception {
        UUID id = UUID.fromString(id(upload(editor, UUID.randomUUID(), file("뗄.pdf", pdf()), document, null, null)));
        String key = storageKey(id);

        Cookie viewer = logins.loginWithPermissions("COST_VIEW");
        assertThat(detach(viewer, id)).hasStatus(HttpStatus.FORBIDDEN);

        assertThat(detach(editor, id)).hasStatus(HttpStatus.OK);
        assertThat(fixtures.get(editor, ATTACHMENTS + "?targetType=TRADE_DOCUMENT&targetId={id}", document))
                .bodyJson()
                .extractingPath("$.data.totalCount")
                .isEqualTo(0);
        assertThat(content(editor, id, null)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(detach(editor, id)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(jdbc.sql("SELECT deleted_by FROM importing.files WHERE id = :id")
                        .param("id", id)
                        .query(UUID.class)
                        .single())
                .isEqualTo(logins.idOf(editor));
        assertThat(Files.exists(ROOT.resolve(key))).isTrue();

        assertThat(detach(editor, UUID.randomUUID())).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void 디스크에_파일이_없으면_500이고_감사_권한자에게_한_번만_알린다() throws Exception {
        UUID id = UUID.fromString(id(upload(editor, UUID.randomUUID(), file("사라진.pdf", pdf()), document, null, null)));
        Files.delete(ROOT.resolve(storageKey(id)));
        UUID auditor = logins.idOf(logins.loginWithPermissions("AUDIT_VIEW"));

        assertThat(code(content(editor, id, null))).isEqualTo("INTERNAL_ERROR");
        assertThat(content(editor, id, null)).hasStatus(HttpStatus.INTERNAL_SERVER_ERROR);

        List<Map<String, Object>> alerts =
                jdbc.sql("""
                        SELECT target_type, target_id, message FROM admin.notifications
                        WHERE recipient_user_id = :user AND notification_type = 'ATTACHMENT_MISSING'
                        """).param("user", auditor).query().listOfRows();
        assertThat(alerts).hasSize(1);
        assertThat(alerts.getFirst().get("target_type")).isEqualTo("TRADE_DOCUMENT");
        assertThat(alerts.getFirst().get("target_id")).isEqualTo(document);
        assertThat((String) alerts.getFirst().get("message")).contains("사라진.pdf");
    }

    @Test
    void 같은_내용이_붙어_있으면_확인을_받고_확인하면_별도_파일로_저장한다() {
        byte[] content = pdf();
        UUID first =
                UUID.fromString(id(upload(editor, UUID.randomUUID(), file("원본.pdf", content), document, null, null)));

        UUID other = document();
        MvcTestResult warned = upload(editor, UUID.randomUUID(), file("다른 이름.pdf", content), other, null, null);
        assertThat(warned).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(code(warned)).isEqualTo("CONFIRMATION_REQUIRED");
        assertThat(warned)
                .bodyJson()
                .extractingPath("$.data.details.warnings[0].code")
                .isEqualTo("FILE_DUPLICATE");
        assertThat(warned)
                .bodyJson()
                .extractingPath("$.data.details.warnings[0].attachments[0].id")
                .isEqualTo(first.toString());
        assertThat(warned)
                .bodyJson()
                .extractingPath("$.data.details.warnings[0].attachments[0].target.id")
                .isEqualTo(document.toString());

        MvcTestResult confirmed =
                upload(editor, UUID.randomUUID(), file("다른 이름.pdf", content), other, null, "FILE_DUPLICATE");
        assertThat(confirmed).hasStatus(HttpStatus.CREATED);
        assertThat(jdbc.sql("SELECT count(DISTINCT storage_key) FROM importing.files WHERE id IN (:a, :b)")
                        .param("a", first)
                        .param("b", UUID.fromString(id(confirmed)))
                        .query(Long.class)
                        .single())
                .isEqualTo(2L);
    }

    @Test
    void 같은_키로_다시_보내면_한_번만_저장하고_다른_파일이면_막는다() {
        UUID key = UUID.randomUUID();
        byte[] content = pdf();
        MvcTestResult first = upload(editor, key, file("a.pdf", content), document, null, null);
        MvcTestResult again = upload(editor, key, file("a.pdf", content), document, null, null);
        assertThat(id(again)).isEqualTo(id(first));
        assertThat(jdbc.sql("SELECT count(*) FROM importing.files WHERE target_id = :doc")
                        .param("doc", document)
                        .query(Long.class)
                        .single())
                .isEqualTo(1L);

        assertThat(code(upload(editor, key, file("a.pdf", pdf()), document, null, null)))
                .isEqualTo("REQUEST_KEY_REUSED");
    }

    private MvcTestResult upload(
            Cookie session, UUID key, MockMultipartFile file, UUID targetId, String note, String confirmed) {
        MockMultipartHttpServletRequestBuilder request = MockMvcRequestBuilders.multipart(ATTACHMENTS)
                .file(file)
                .param("targetType", "TRADE_DOCUMENT")
                .param("targetId", targetId.toString());
        if (note != null) {
            request.param("note", note);
        }
        if (confirmed != null) {
            request.param("confirmedWarnings", confirmed);
        }
        request.cookie(session).with(xsrf()).header("Idempotency-Key", key.toString());
        return mvc.perform(request);
    }

    private MvcTestResult content(Cookie session, UUID id, String disposition) {
        String uri = ATTACHMENTS + "/" + id + "/content" + (disposition == null ? "" : "?disposition=" + disposition);
        return mvc.get().uri(uri).cookie(session).exchange();
    }

    private MvcTestResult detach(Cookie session, UUID id) {
        return mvc.delete()
                .uri(ATTACHMENTS + "/{id}", id)
                .cookie(session)
                .with(TestLogins.xsrf())
                .exchange();
    }

    private String storageKey(UUID id) {
        return jdbc.sql("SELECT storage_key FROM importing.files WHERE id = :id")
                .param("id", id)
                .query(String.class)
                .single();
    }

    private static MockMultipartFile file(String name, byte[] content) {
        return new MockMultipartFile("file", name, "application/octet-stream", content);
    }

    /** 테스트마다 내용이 달라 같은 내용 경고가 서로 섞이지 않는다. */
    private static byte[] pdf() {
        return ("%PDF-1.7\n" + UUID.randomUUID()).getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] png() {
        byte[] head = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
        return concat(head, UUID.randomUUID().toString().getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] jpeg() {
        byte[] head = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0};
        return concat(head, UUID.randomUUID().toString().getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    private static String id(MvcTestResult result) {
        return read(result, "$.data.id");
    }

    private static String code(MvcTestResult result) {
        return read(result, "$.code");
    }

    private static String read(MvcTestResult result, String path) {
        try {
            return JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), path);
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private String documentNo(UUID id) {
        return jdbc.sql("SELECT document_no FROM project.trade_documents WHERE id = :id")
                .param("id", id)
                .query(String.class)
                .single();
    }

    private UUID document() {
        UUID project = jdbc.sql("""
                        INSERT INTO project.projects (project_code, project_name, status, created_by)
                        VALUES (:code, '첨부 시험', 'ACTIVE', uuidv7()) RETURNING id
                        """)
                .param("code", StockFixtures.newCode("AT-"))
                .query(UUID.class)
                .single();
        return jdbc.sql("""
                        INSERT INTO project.trade_documents
                            (project_id, trade_type, partner_id, document_no, document_date, status, created_by)
                        VALUES (:project, 'PURCHASE', :partner, :no, '2026-12-01', 'DRAFT', uuidv7())
                        RETURNING id
                        """)
                .param("project", project)
                .param("partner", fixtures.partner())
                .param("no", StockFixtures.newCode("AT-"))
                .query(UUID.class)
                .single();
    }
}
