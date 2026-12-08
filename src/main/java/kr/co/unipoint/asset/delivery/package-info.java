/** 발주·입고 잔량, 납품, 직납. 허용 의존은 docs/dev/directory-structure.md 5절. */
@ApplicationModule(
        allowedDependencies = {
            "project :: api",
            "inventory :: api",
            "inventory :: response",
            "equipment :: api",
            "product :: api",
            "partner :: api",
            "user :: api",
            "common :: api"
        })
package kr.co.unipoint.asset.delivery;

import org.springframework.modulith.ApplicationModule;
