/** 제품 마스터, 구성 묶음. 허용 의존은 docs/dev/directory-structure.md 5절. */
@ApplicationModule(allowedDependencies = {"admin", "user :: api", "common :: api"})
package kr.co.unipoint.asset.product;

import org.springframework.modulith.ApplicationModule;
