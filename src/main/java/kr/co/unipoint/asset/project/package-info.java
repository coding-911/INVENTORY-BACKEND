/** 프로젝트, 매입·매출·선발주 문서, 비교. 허용 의존은 docs/dev/directory-structure.md 5절. */
@ApplicationModule(
        allowedDependencies = {
            "product :: api",
            "partner :: api",
            "inventory :: api",
            "admin",
            "user :: api",
            "common :: api"
        })
package kr.co.unipoint.asset.project;

import org.springframework.modulith.ApplicationModule;
