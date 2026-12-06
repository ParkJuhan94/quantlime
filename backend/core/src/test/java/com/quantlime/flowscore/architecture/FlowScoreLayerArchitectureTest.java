package com.quantlime.flowscore.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** {@code TradingFlowLayerArchitectureTest}와 같은 규칙을 {@code com.quantlime.flowscore}에 고정한다. */
@Tag("unit")
class FlowScoreLayerArchitectureTest {

    private static JavaClasses classes;

    @BeforeAll
    static void importClasses() {
        classes = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.quantlime.flowscore");
    }

    @Test
    @DisplayName("[service는 어느 도메인의 repository도 직접 참조하지 않는다]")
    void serviceMustNotAccessRepositoryDirectly() {
        noClasses()
            .that().resideInAPackage("com.quantlime.flowscore.service..")
            .should().dependOnClassesThat().resideInAPackage("..repository..")
            .check(classes);
    }

    @Test
    @DisplayName("[service는 외부 연동 클라이언트(infra)를 직접 참조하지 않는다 - 엔진 호출은 Processor가 맡는다]")
    void serviceMustNotAccessInfraClientDirectly() {
        noClasses()
            .that().resideInAPackage("com.quantlime.flowscore.service..")
            .should().dependOnClassesThat().resideInAPackage("com.quantlime.infra.python")
            .check(classes);
    }

    @Test
    @DisplayName("[implement는 service를 참조하지 않는다]")
    void implementMustNotAccessServiceBack() {
        noClasses()
            .that().resideInAPackage("com.quantlime.flowscore.implement..")
            .should().dependOnClassesThat().resideInAPackage("com.quantlime.flowscore.service..")
            .check(classes);
    }

    @Test
    @DisplayName("[repository는 상위 레이어(service/implement)를 참조하지 않는다]")
    void repositoryMustNotAccessUpperLayers() {
        noClasses()
            .that().resideInAPackage("com.quantlime.flowscore.repository..")
            .should().dependOnClassesThat().resideInAnyPackage(
                "com.quantlime.flowscore.service..", "com.quantlime.flowscore.implement..")
            .check(classes);
    }
}
