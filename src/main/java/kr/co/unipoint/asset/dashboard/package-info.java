/** 홈 집계와 프로젝트 진행표 (읽기 전용). 허용 의존은 docs/dev/directory-structure.md 5절. 다른 모듈의 테이블은 조회 SQL로만 읽는다. */
@ApplicationModule(
        allowedDependencies = {
            "project",
            "inventory",
            "product",
            "warehouse",
            "allocation",
            "user :: api",
            "common :: api"
        })
package kr.co.unipoint.asset.dashboard;

import org.springframework.modulith.ApplicationModule;
