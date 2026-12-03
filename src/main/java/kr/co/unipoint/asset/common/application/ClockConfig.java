package kr.co.unipoint.asset.common.application;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** "오늘"을 계산하는 시계. 업무 날짜는 서울 날짜로 본다(docs/dev/conventions.md). 테스트는 이 빈을 바꿔 날짜를 고정할 수 있다. */
@Configuration
class ClockConfig {

    @Bean
    Clock clock() {
        return Clock.system(ZoneId.of("Asia/Seoul"));
    }
}
