package es.clavei.coworkrag.architecture;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Las cuatro reglas de dependencia. No analiza los tests: {@code ChunkTest} vive en
 * {@code domain} y usa JUnit. Las reglas de paquetes que aún no existen permiten
 * {@code allowEmptyShould}: ArchUnit, si no, falla cuando no hay clases que mirar.
 */
@AnalyzeClasses(packages = "es.clavei.coworkrag", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    private static final DescribedPredicate<JavaClass> VALUE_OR_ENVIRONMENT =
            new DescribedPredicate<>("@Value or Environment") {
                @Override
                public boolean test(JavaClass javaClass) {
                    String name = javaClass.getName();
                    return "org.springframework.beans.factory.annotation.Value".equals(name)
                            || "org.springframework.core.env.Environment".equals(name);
                }
            };

    @ArchTest
    static final ArchRule domainDependsOnlyOnJavaAndItself = classes()
            .that().resideInAPackage("..domain..")
            .should().onlyDependOnClassesThat()
            .resideInAnyPackage("java..", "es.clavei.coworkrag.domain..");

    @ArchTest
    static final ArchRule applicationAndEvaluationDoNotDependOnAdaptersConfigOrApi = noClasses()
            .that().resideInAnyPackage("..application..", "..evaluation..")
            .should().dependOnClassesThat()
            .resideInAnyPackage("..adapters..", "..config..", "..api..")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule apiDoesNotDependOnAdapters = noClasses()
            .that().resideInAPackage("..api..")
            .should().dependOnClassesThat()
            .resideInAPackage("..adapters..")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule onlyConfigReadsProperties = noClasses()
            .that().resideOutsideOfPackage("..config..")
            .should().dependOnClassesThat(VALUE_OR_ENVIRONMENT);
}
