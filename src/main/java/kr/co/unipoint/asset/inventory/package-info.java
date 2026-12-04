/** 재고 원장 (처리 묶음, 원장, 재고 조회). 허용 의존은 docs/dev/directory-structure.md 5절. */
@ApplicationModule(
        allowedDependencies = {
            "product :: api",
            "warehouse :: api",
            "partner :: api",
            "admin :: api",
            "user :: api",
            "common :: api"
        })
package kr.co.unipoint.asset.inventory;

import org.springframework.modulith.ApplicationModule;
