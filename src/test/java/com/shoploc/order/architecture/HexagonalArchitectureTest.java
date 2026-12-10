package com.shoploc.order.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Checks the dependency rule of the hexagonal architecture: dependencies point inwards.
 * infrastructure -> application -> domain, never the other way.
 */
@AnalyzeClasses(packages = "com.shoploc.order", importOptions = ImportOption.DoNotIncludeTests.class)
class HexagonalArchitectureTest {

    private static final String DOMAIN = "com.shoploc.order.domain..";
    private static final String APPLICATION = "com.shoploc.order.application..";
    private static final String INFRASTRUCTURE = "com.shoploc.order.infrastructure..";

    @ArchTest
    static final ArchRule domainDoesNotUseSpringOrJpa = noClasses().that().resideInAPackage(DOMAIN)
            .should().dependOnClassesThat().resideInAnyPackage("org.springframework..", "jakarta.persistence..",
                    "org.hibernate..")
            .because("the domain must be pure Java (GLOP-98 acceptance criterion)");

    @ArchTest
    static final ArchRule domainDoesNotUseOuterLayers = noClasses().that().resideInAPackage(DOMAIN)
            .should().dependOnClassesThat().resideInAnyPackage(APPLICATION, INFRASTRUCTURE);

    @ArchTest
    static final ArchRule applicationDoesNotUseSpringOrJpa = noClasses().that().resideInAPackage(APPLICATION)
            .should().dependOnClassesThat().resideInAnyPackage("org.springframework..", "jakarta.persistence..",
                    "org.hibernate..")
            .because("use cases are plain Java; Spring wiring lives in infrastructure.config");

    @ArchTest
    static final ArchRule applicationDoesNotUseInfrastructure = noClasses().that().resideInAPackage(APPLICATION)
            .should().dependOnClassesThat().resideInAPackage(INFRASTRUCTURE);
}
