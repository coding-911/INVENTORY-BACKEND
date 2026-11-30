package kr.co.unipoint.asset.common.web;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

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
                        .title("자산관리 API")
                        .version("v1")
                        .description("규칙은 docs/api/api-spec.md, API별 권한은 docs/rules/permissions.md를 본다."))
                .servers(List.of(new Server().url("/")));
    }
}
