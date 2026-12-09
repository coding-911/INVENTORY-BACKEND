/** 차입·대여 (대차). 허용 의존은 docs/dev/directory-structure.md 5절. */
@ApplicationModule(
        allowedDependencies = {
            "inventory",
            "equipment",
            "allocation",
            "project",
            "project :: api",
            "delivery",
            "partner",
            "partner :: api",
            "product",
            "product :: api",
            "admin",
            "admin :: api",
            "user :: api",
            "common :: api"
        })
package kr.co.unipoint.asset.loan;

import org.springframework.modulith.ApplicationModule;
