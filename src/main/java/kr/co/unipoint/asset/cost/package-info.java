/** 원가·판매 금액·마진. 허용 의존은 docs/dev/directory-structure.md 5절. */
@ApplicationModule(
        allowedDependencies = {
            "project :: api",
            "product",
            "loan",
            "inventory :: api",
            "delivery",
            "equipment",
            "allocation",
            "admin",
            "user :: api",
            "common :: api"
        })
package kr.co.unipoint.asset.cost;

import org.springframework.modulith.ApplicationModule;
