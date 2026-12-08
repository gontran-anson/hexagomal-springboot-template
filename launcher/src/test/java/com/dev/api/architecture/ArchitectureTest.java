package com.dev.api.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Les règles de l'hexagone que Maven ne peut pas voir.
 *
 * Maven garantit déjà la direction entre modules (le domaine ne dépend de rien, l'application ne voit
 * pas l'infrastructure…). Ces règles protègent ce qui se joue <b>à l'intérieur</b> des packages.
 * Si un test casse ici, ce n'est pas le test qu'il faut changer : relire docs/ARCHITECTURE.md.
 */
@AnalyzeClasses(packages = "com.dev.api", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    private static final String[] DOMAIN = {"..model..", "..port..", "..service..", "..exception.."};

    /** Le domaine est du Java pur : ni Spring, ni JPA, ni Jackson, ni Lombok — seulement le JDK. */
    @ArchTest
    static final ArchRule domain_depends_only_on_the_jdk = classes()
            .that().resideInAnyPackage(DOMAIN)
            .should().onlyDependOnClassesThat()
            .resideInAnyPackage("java..", "com.dev.api..");

    /** Le domaine ne connaît ni ses contrôleurs ni ses adaptateurs. */
    @ArchTest
    static final ArchRule domain_does_not_know_its_adapters = noClasses()
            .that().resideInAnyPackage(DOMAIN)
            .should().dependOnClassesThat().resideInAnyPackage("..controller..", "..adapter..");

    /** Les ports sont des contrats : uniquement des interfaces. */
    @ArchTest
    static final ArchRule ports_are_interfaces = classes()
            .that().resideInAnyPackage("..port.api..", "..port.spi..")
            .and().areTopLevelClasses()
            .should().beInterfaces()
            .orShould().beRecords();

    /**
     * Un contrôleur appelle le domaine par un port API, et rien d'autre : ni un service concret,
     * ni un port SPI, ni un adaptateur.
     */
    @ArchTest
    static final ArchRule controllers_go_through_api_ports = noClasses()
            .that().resideInAPackage("..controller..")
            .should().dependOnClassesThat().resideInAnyPackage("..port.spi..", "..service..", "..adapter..");

    /** Un adaptateur implémente un port SPI ; il n'appelle ni les services ni les contrôleurs (sinon : cycle). */
    @ArchTest
    static final ArchRule adapters_do_not_call_services = noClasses()
            .that().resideInAPackage("..adapter..")
            .should().dependOnClassesThat().resideInAnyPackage("..service..", "..controller..");

    /** Un service du domaine est l'implémentation d'un port API. */
    @ArchTest
    static final ArchRule services_implement_an_api_port = classes()
            .that().resideInAPackage("..service..")
            .and().areTopLevelClasses()
            .should().implement(com.tngtech.archunit.base.DescribedPredicate.describe("a port.api interface",
                    c -> c.getPackageName().contains(".port.api")));
}
