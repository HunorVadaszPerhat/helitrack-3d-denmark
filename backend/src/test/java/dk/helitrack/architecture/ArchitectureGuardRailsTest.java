package dk.helitrack.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import jakarta.persistence.Entity;

/**
 * Executable architecture guard rails for HeliTrack 3D Denmark (Sub-Task 1.2.5).
 *
 * <p>Enforces hexagonal (Ports and Adapters) module boundaries on every build by analyzing compiled
 * Java 25 production bytecode under {@code dk.helitrack}, keeping the aviation domain strictly free
 * of Spring, persistence, and Kafka dependencies.
 */
@AnalyzeClasses(packages = "dk.helitrack", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureGuardRailsTest {

  @ArchTest
  static final ArchRule domainMustNotDependOnSpring =
      noClasses()
          .that()
          .resideInAPackage("..domain..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage("org.springframework..")
          .because("the aviation domain must remain independent of Spring Framework and Boot");

  @ArchTest
  static final ArchRule domainMustNotDependOnPersistence =
      noClasses()
          .that()
          .resideInAPackage("..domain..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "jakarta.persistence..",
              "org.hibernate..",
              "java.sql..",
              "javax.sql..",
              "org.flywaydb..",
              "org.locationtech.jts..")
          .because("persistence, ORM, JDBC, and JTS details belong in adapter.out.persistence");

  @ArchTest
  static final ArchRule domainMustNotDependOnKafka =
      noClasses()
          .that()
          .resideInAPackage("..domain..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage("org.apache.kafka..")
          .because("event transport details belong in Kafka adapters, never in the domain model");

  @ArchTest
  static final ArchRule domainMustNotDependOnApplicationOrAdapters =
      noClasses()
          .that()
          .resideInAPackage("..domain..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage("dk.helitrack.application..", "dk.helitrack.adapter..")
          .because("dependencies in hexagonal architecture must point inward toward domain");

  @ArchTest
  static final ArchRule applicationMustNotDependOnAdapters =
      noClasses()
          .that()
          .resideInAPackage("..application..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage("dk.helitrack.adapter..")
          .allowEmptyShould(true)
          .because("application use cases must depend only on domain types and port interfaces");

  @ArchTest
  static final ArchRule jpaEntitiesMustResideInOutboundPersistenceAdapter =
      classes()
          .that()
          .areAnnotatedWith(Entity.class)
          .should()
          .resideInAPackage("dk.helitrack.adapter.out.persistence..")
          .because("JPA entity annotations must never leak into the domain or inbound adapters");

  @ArchTest
  static final ArchRule topLevelPackagesMustBeFreeOfCycles =
      slices()
          .matching("dk.helitrack.(*)..")
          .should()
          .beFreeOfCycles()
          .because("cyclic dependencies break modular monolith isolation");
}
