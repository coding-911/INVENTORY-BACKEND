package kr.co.unipoint.asset.common.web;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

/**
 * API 문서(springdoc)의 머리 정보. 프론트 저장소가 {@code docs/api/openapi.json}에서 타입을 만든다 (ADR-18).
 *
 * <p>서버 주소를 {@code /}로 고정한다. 요청한 주소(개발 PC·테스트)에 따라 파일 내용이 바뀌지 않게 하고, 화면과 API가 같은 주소를 쓰기 때문이다(API
 * 명세서 1.3).
 */
@Configuration(proxyBeanMethods = false)
class OpenApiConfig {

    @Bean
    OpenAPI assetOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("재고관리 API")
                        .version("v1")
                        .description("규칙은 docs/api/api-spec.md, API별 권한은 docs/rules/permissions.md를 본다."))
                .servers(List.of(new Server().url("/")));
    }

    /**
     * operationId = 컨트롤러 이름({@code Controller} 뺌, 첫 글자 소문자) + 메서드 이름(첫 글자 대문자). 예: {@code CurrencyController.list} →
     * {@code currencyList}. 메서드 이름만 쓰면 컨트롤러가 늘 때 springdoc이 {@code list_1}처럼 번호를 붙이고, 그 번호는 API가 추가되는 순서에 따라
     * 바뀐다. 겹치면 OpenApiSpecTest가 실패한다.
     */
    @Bean
    OperationCustomizer operationIdByController() {
        return (operation, handlerMethod) -> {
            String controller = handlerMethod.getBeanType().getSimpleName().replaceFirst("Controller$", "");
            return operation.operationId(StringUtils.uncapitalize(controller)
                    + StringUtils.capitalize(handlerMethod.getMethod().getName()));
        };
    }
}
