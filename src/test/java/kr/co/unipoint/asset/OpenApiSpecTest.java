package kr.co.unipoint.asset;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import kr.co.unipoint.asset.support.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 커밋된 {@code docs/api/openapi.json}이 지금 코드의 API 문서와 같은지 본다 (ADR-18, docs/dev/tech-stack.md 2절 API 문서).
 *
 * <p>API를 바꾸면 이 테스트가 실패한다. 다음 명령으로 파일을 다시 만들어 같은 PR에 커밋한다.
 *
 * <pre>./gradlew test --tests '*OpenApiSpecTest' -Popenapi.update=true</pre>
 */
@SpringBootTest(properties = "springdoc.api-docs.enabled=true")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class OpenApiSpecTest {

    private static final Path SPEC = Path.of("docs/api/openapi.json");

    @Autowired
    MockMvcTester mvc;

    @Test
    void 커밋된_openapi_json이_코드와_같다() throws IOException {
        MvcTestResult result = mvc.get().uri("/v3/api-docs").exchange();
        assertThat(result).hasStatus(HttpStatus.OK);
        String current = normalize(result.getResponse().getContentAsString(StandardCharsets.UTF_8));

        if (Boolean.getBoolean("openapi.update")) {
            Files.writeString(SPEC, current, StandardCharsets.UTF_8);
            return;
        }

        assertThat(Files.exists(SPEC))
                .as("docs/api/openapi.json이 없다. -Popenapi.update=true로 만든다")
                .isTrue();
        assertThat(normalize(Files.readString(SPEC, StandardCharsets.UTF_8)))
                .as(
                        "docs/api/openapi.json이 코드와 다르다. ./gradlew test --tests '*OpenApiSpecTest' -Popenapi.update=true 로 다시 만들어 커밋한다")
                .isEqualTo(current);
    }

    /**
     * operationId는 "컨트롤러 + 메서드" 규칙(OpenApiConfig)으로 만들고 겹치지 않는다. 겹치면 springdoc이 {@code _1}을 붙이므로 밑줄이 있으면 겹친
     * 것이다. 컨트롤러 안에서 메서드 이름을 다르게 지어 고친다.
     */
    @Test
    void operationId는_겹치지_않고_컨트롤러와_메서드_이름으로_만든다() throws IOException {
        MvcTestResult result = mvc.get().uri("/v3/api-docs").exchange();
        assertThat(result).hasStatus(HttpStatus.OK);
        List<String> ids = JsonPath.read(
                result.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.paths.*.*.operationId");

        assertThat(ids)
                .isNotEmpty()
                .doesNotHaveDuplicates()
                .allMatch(id -> id.matches("[a-z][A-Za-z0-9]*"), "카멜 표기, 밑줄 없음");
        assertThat(ids).contains("currencyList", "authLogin", "authLogout", "authMe");
    }

    /** 줄바꿈을 LF로, 파일 끝 줄바꿈 하나로 맞춘다. */
    private static String normalize(String json) {
        return json.replace("\r\n", "\n").strip() + "\n";
    }
}
