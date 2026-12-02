package kr.co.unipoint.asset;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import jakarta.persistence.Entity;
import org.junit.jupiter.api.Test;

/**
 * 모듈 안 계층 규칙 검사 (docs/dev/directory-structure.md 4·7절, ADR-19). 모듈 사이 규칙은 {@link ModularityTest}가 본다.
 *
 * <pre>
 * web → application → domain ← infrastructure
 * api는 자기 모듈의 api만(다른 모듈의 api·common api는 ModularityTest가 본다)
 * </pre>
 */
class LayerRulesTest {

    private static final String BASE = "kr.co.unipoint.asset";

    private final JavaClasses classes = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(BASE);

    @Test
    void web은_infrastructure를_쓰지_않는다() {
        noClasses()
                .that()
                .resideInAPackage(BASE + "..web..")
                .should()
                .dependOnClassesThat()
                .resideInAPackage(BASE + "..infrastructure..")
                .check(classes);
    }

    @Test
    void web은_엔티티를_쓰지_않는다() {
        noClasses()
                .that()
                .resideInAPackage(BASE + "..web..")
                .should()
                .dependOnClassesThat()
                .areAnnotatedWith(Entity.class)
                .check(classes);
    }

    @Test
    void application은_web과_infrastructure를_모른다() {
        noClasses()
                .that()
                .resideInAPackage(BASE + "..application..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(BASE + "..web..", BASE + "..infrastructure..")
                .check(classes);
    }

    @Test
    void domain은_다른_계층과_Spring_Data_JDBC를_모른다() {
        noClasses()
                .that()
                .resideInAPackage(BASE + "..domain..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        BASE + "..web..",
                        BASE + "..application..",
                        BASE + "..infrastructure..",
                        "org.springframework.data..",
                        "org.springframework.jdbc..")
                .check(classes);
    }

    @Test
    void infrastructure는_web을_모른다() {
        noClasses()
                .that()
                .resideInAPackage(BASE + "..infrastructure..")
                .should()
                .dependOnClassesThat()
                .resideInAPackage(BASE + "..web..")
                .check(classes);
    }

    @Test
    void api는_자기_모듈의_다른_계층을_모른다() {
        noClasses()
                .that()
                .resideInAPackage(BASE + "..api..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        BASE + "..web..", BASE + "..application..", BASE + "..domain..", BASE + "..infrastructure..")
                .check(classes);
    }
}
