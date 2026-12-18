package com.shoploc.order.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Checks the layered architecture of GLOP-98 / GLOP-171: controller -> service -> repository (and client),
 * never the other way, and a controller never reaches a repository or store-service directly.
 * entity, dto, exception and config are shared by the layers.
 */
@AnalyzeClasses(packages = "com.shoploc.order", importOptions = ImportOption.DoNotIncludeTests.class)
class LayeredArchitectureTest {

    private static final String CONTROLLER = "com.shoploc.order.controller..";
    private static final String SERVICE = "com.shoploc.order.service..";
    private static final String REPOSITORY = "com.shoploc.order.repository..";
    private static final String CLIENT = "com.shoploc.order.client..";

    @ArchTest
    static final ArchRule layersAreRespected = layeredArchitecture().consideringOnlyDependenciesInLayers()
            .layer("Controller").definedBy(CONTROLLER)
            .layer("Service").definedBy(SERVICE)
            .layer("Repository").definedBy(REPOSITORY)
            .layer("Client").definedBy(CLIENT)
            .whereLayer("Controller").mayNotBeAccessedByAnyLayer()
            .whereLayer("Service").mayOnlyBeAccessedByLayers("Controller")
            .whereLayer("Repository").mayOnlyBeAccessedByLayers("Service")
            .whereLayer("Client").mayOnlyBeAccessedByLayers("Service");

    @ArchTest
    static final ArchRule entitiesAndDtosDoNotUseTheLayers = noClasses()
            .that().resideInAnyPackage("com.shoploc.order.entity..", "com.shoploc.order.dto..")
            .should().dependOnClassesThat().resideInAnyPackage(CONTROLLER, SERVICE, REPOSITORY, CLIENT)
            .because("entities and DTOs are plain data shared by every layer");

    @ArchTest
    static final ArchRule constructorInjectionOnly = noFields().should().beAnnotatedWith(Autowired.class)
            .because("dependencies are injected through the constructor (GLOP-98)");
}
