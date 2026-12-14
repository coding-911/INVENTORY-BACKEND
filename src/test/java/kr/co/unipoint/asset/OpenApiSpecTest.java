package kr.co.unipoint.asset;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.io.IOException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.support.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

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

    // 업무 API의 매핑. Actuator도 같은 종류의 매핑(controllerEndpointHandlerMapping)을 만들어 이름으로 고른다
    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping handlerMapping;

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

    /**
     * OpenAPI 스키마 이름은 record의 짧은 이름이다. 요청·응답에 쓰는 record 중 짧은 이름이 같은 것은 필드가 모두 같아야 한다(예: 모듈마다 둔
     * {@code ProductRef}). 다르면 springdoc이 하나를 말없이 덮어써 프론트 타입이 틀린다. 겹치면 {@code OpeningLine}처럼 이름을 다르게 짓는다.
     */
    @Test
    void 요청_응답_record의_짧은_이름이_같으면_필드도_같다() {
        Set<Class<?>> records = new HashSet<>();
        for (HandlerMethod method : handlerMapping.getHandlerMethods().values()) {
            collect(method.getMethod().getGenericReturnType(), records);
            Arrays.stream(method.getMethodParameters())
                    .filter(p -> p.hasParameterAnnotation(RequestBody.class))
                    .forEach(p -> collect(p.getGenericParameterType(), records));
        }
        Map<String, Set<String>> shapesByName = records.stream()
                .collect(Collectors.groupingBy(
                        Class::getSimpleName, Collectors.mapping(OpenApiSpecTest::shape, Collectors.toSet())));

        assertThat(records).isNotEmpty();
        assertThat(shapesByName)
                .allSatisfy((name, shapes) -> assertThat(shapes)
                        .as("짧은 이름이 %s인 record의 필드가 서로 다르다", name)
                        .hasSize(1));
    }

    private static void collect(Type type, Set<Class<?>> found) {
        if (type instanceof ParameterizedType parameterized) {
            collect(parameterized.getRawType(), found);
            Arrays.stream(parameterized.getActualTypeArguments()).forEach(arg -> collect(arg, found));
        } else if (type instanceof Class<?> c
                && c.isRecord()
                && c.getPackageName().startsWith("kr.co.unipoint.asset")
                && found.add(c)) {
            Arrays.stream(c.getRecordComponents()).forEach(rc -> collect(rc.getGenericType(), found));
        }
    }

    /** 필드 이름과 타입(패키지·바깥 클래스 이름을 뺀 짧은 이름). */
    private static String shape(Class<?> record) {
        return Arrays.stream(record.getRecordComponents())
                .map(rc ->
                        rc.getName() + ":" + rc.getGenericType().getTypeName().replaceAll("[\\w.]*[.$]", ""))
                .collect(Collectors.joining(","));
    }

    /** 줄바꿈을 LF로, 파일 끝 줄바꿈 하나로 맞춘다. */
    private static String normalize(String json) {
        return json.replace("\r\n", "\n").strip() + "\n";
    }
}
