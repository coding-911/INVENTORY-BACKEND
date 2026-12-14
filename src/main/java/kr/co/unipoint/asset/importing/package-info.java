/** 증빙 첨부. 허용 의존은 docs/dev/directory-structure.md 5절. */
@ApplicationModule(allowedDependencies = {"project", "project :: api", "user :: api", "admin", "common :: api"})
package kr.co.unipoint.asset.importing;

import org.springframework.modulith.ApplicationModule;
