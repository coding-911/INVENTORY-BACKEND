/** 창고·보관 위치. 허용 의존은 docs/dev/directory-structure.md 5절. */
@ApplicationModule(allowedDependencies = {"partner :: api", "user :: api", "common :: api"})
package kr.co.unipoint.asset.warehouse;

import org.springframework.modulith.ApplicationModule;
