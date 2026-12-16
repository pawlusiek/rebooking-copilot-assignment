package com.rebooking

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import spock.lang.Shared
import spock.lang.Specification

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses

/**
 * Guards the hexagonal dependency rule: adapter -> application -> domain.
 */
class ArchitectureSpec extends Specification {

    @Shared
    def classes = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages('com.rebooking')

    def "the domain depends on neither the application nor the adapters"() {
        expect:
        noClasses().that().resideInAPackage('com.rebooking.domain..')
                .should().dependOnClassesThat().resideInAnyPackage('com.rebooking.application..', 'com.rebooking.adapter..')
                .check(classes)
    }

    def "the application does not depend on the adapters"() {
        expect:
        noClasses().that().resideInAPackage('com.rebooking.application..')
                .should().dependOnClassesThat().resideInAPackage('com.rebooking.adapter..')
                .check(classes)
    }

    def "the domain uses no JSON library"() {
        expect:
        noClasses().that().resideInAPackage('com.rebooking.domain..')
                .should().dependOnClassesThat().resideInAPackage('com.fasterxml..')
                .check(classes)
    }
}
