/** 스탁·프로젝트 배정. 허용 의존은 docs/dev/directory-structure.md 5절. */
@ApplicationModule(
        allowedDependencies = {
            "inventory :: api",
            "project :: api",
            "product :: api",
            "admin :: api",
            "user :: api",
            "common :: api"
        })
package kr.co.unipoint.asset.allocation;

import org.springframework.modulith.ApplicationModule;
