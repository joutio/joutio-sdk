package com.joutio.axon.test;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaField;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.CompositeArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import org.axonframework.commandhandling.CommandHandler;
import org.axonframework.spring.stereotype.Aggregate;
import org.jmolecules.archunit.JMoleculesArchitectureRules;
import org.jmolecules.archunit.JMoleculesDddRules;
import org.jmolecules.architecture.cqrs.Command;
import org.jmolecules.architecture.cqrs.QueryModel;
import org.jmolecules.architecture.hexagonal.PrimaryAdapter;
import org.jmolecules.architecture.hexagonal.PrimaryPort;
import org.jmolecules.architecture.hexagonal.SecondaryAdapter;
import org.jmolecules.architecture.hexagonal.SecondaryPort;
import org.jmolecules.ddd.types.AggregateRoot;
import org.jmolecules.ddd.types.Entity;
import org.jmolecules.ddd.annotation.Service;
import org.jmolecules.ddd.types.Identifier;
import org.jmolecules.ddd.types.ValueObject;
import org.jmolecules.event.types.DomainEvent;

import java.util.Map;
import java.util.stream.Stream;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;

/**
 * Règles d'architecture communes des services (ADR 0004), à exécuter dans les tests du module {@code -infrastructure},
 * qui voit le domaine et l'infrastructure :
 *
 * <pre>{@code
 * @AnalyzeClasses(packages = "com.joutio.game", importOptions = ImportOption.DoNotIncludeTests.class)
 * class ArchitectureTest {
 *     @ArchTest
 *     static final ArchRule architecture = JoutioArchitectureRules.all();
 * }
 * }</pre>
 */
public final class JoutioArchitectureRules {

    /** Le port qu'un handler de commande d'agrégat peut recevoir ({@code joutio-microservice-core}). */
    private static final String AGGREGATE_PORT = "com.joutio.microservice.core.application.port.AggregatePort";

    private JoutioArchitectureRules() {
    }

    /** Toutes les règles. */
    public static ArchRule all() {
        return CompositeArchRule.of(layers())
                .and(domainIsFrameworkFree())
                .and(aggregateRoots())
                .and(aggregatesDoNoIo())
                .and(domainEvents())
                .and(commands())
                .and(valueObjects())
                .and(conceptsOverPrimitives())
                .and(domainServices())
                .and(primaryAdapters())
                .and(queryModels())
                .and(ports())
                .and(secondaryAdapters())
                .and(JMoleculesDddRules.all())
                .and(JMoleculesArchitectureRules.ensureHexagonal())
                .allowEmptyShould(true);
    }

    /** {@code infrastructure → application → domain}, jamais l'inverse. */
    public static ArchRule layers() {
        return CompositeArchRule.of(noClasses().that().resideInAPackage("com.joutio.*.domain..")
                        .should().dependOnClassesThat().resideInAnyPackage("com.joutio.*.application..",
                                "com.joutio.*.infrastructure..")
                        .because("le domaine ne connaît ni l'application ni l'infrastructure"))
                .and(noClasses().that().resideInAPackage("com.joutio.*.application..")
                        .should().dependOnClassesThat().resideInAPackage("com.joutio.*.infrastructure..")
                        .because("l'application ne connaît pas l'infrastructure"));
    }

    /**
     * Les records servis aux lecteurs (top-level de {@code domain/query}) sont des {@link QueryModel} ; les messages de
     * requête sont les records imbriqués de l'interface {@code XxxQuery}.
     */
    public static ArchRule queryModels() {
        return classes().that().resideInAPackage("com.joutio.*.domain.query..")
                .and().areTopLevelClasses().and().areRecords()
                .should().beAnnotatedWith(QueryModel.class)
                .because("un record servi aux lecteurs est un modèle de lecture");
    }

    /** Ni Spring, ni JPA dans le domaine (seule exception : la recherche paginée du SDK). */
    public static ArchRule domainIsFrameworkFree() {
        return noClasses().that().resideInAPackage("com.joutio.*.domain..")
                .should().dependOnClassesThat(frameworkOutsideSearch())
                .because("un domain/ n'importe ni Spring ni JPA");
    }

    /**
     * Types jMolecules : une classe {@code *Aggregate} est une racine {@link AggregateRoot} annotée {@code @Aggregate}, et
     * réciproquement ; racines et entités internes vivent dans l'application du service ({@code application/aggregate},
     * {@code application/entity}), jamais dans le contrat publié ({@code domain}) ; un {@link Identifier} est un record ou
     * un enum du domaine. Les annotations DDD de jMolecules ne remplacent pas ces types.
     */
    public static ArchRule aggregateRoots() {
        return CompositeArchRule.of(classes().that().haveSimpleNameEndingWith("Aggregate")
                        .and().resideInAPackage("..application.aggregate..")
                        .should().beAssignableTo(AggregateRoot.class)
                        .andShould().beAnnotatedWith(Aggregate.class)
                        .because("seule une racine porte le suffixe Aggregate"))
                .and(classes().that().areAssignableTo(AggregateRoot.class).and().areNotInterfaces()
                        .should().haveSimpleNameEndingWith("Aggregate")
                        .andShould().beAnnotatedWith(Aggregate.class)
                        .andShould().resideInAPackage("com.joutio.*.application.aggregate..")
                        .because("une racine vit dans application/aggregate : le contrat publié (domain) ne l'expose pas"))
                .and(classes().that().areAnnotatedWith(Aggregate.class)
                        .should().beAssignableTo(AggregateRoot.class))
                .and(classes().that().areAssignableTo(Entity.class).and().areNotAssignableTo(AggregateRoot.class)
                        .and().areNotInterfaces()
                        .should().resideInAPackage("com.joutio.*.application.entity..")
                        .andShould().haveSimpleNameEndingWith("Entity")
                        .because("une entité interne vit dans application/entity et son nom finit par Entity"))
                .and(classes().that().resideInAPackage("com.joutio.*.domain.identifier..").and().areTopLevelClasses()
                        .should().beAssignableTo(Identifier.class)
                        .because("domain/identifier ne contient que des identifiants"))
                .and(classes().that().resideInAPackage("com.joutio.*.application.entity..").and().areTopLevelClasses()
                        .should().beAssignableTo(Entity.class)
                        .because("application/entity ne contient que des entités"))
                .and(classes().that().resideInAPackage("com.joutio.*.application.aggregate..").and().areTopLevelClasses()
                        .should().beAssignableTo(AggregateRoot.class)
                        .because("application/aggregate ne contient que des racines"))
                .and(noClasses().should().resideInAnyPackage("com.joutio.*.domain.aggregate..",
                                "com.joutio.*.domain.entity..", "com.joutio.*.domain.port..")
                        .because("racines, entités et ports vivent dans l'application, hors du contrat publié"))
                .and(classes().that().areAssignableTo(Identifier.class).and().areNotInterfaces()
                        .should().resideInAPackage("com.joutio.*.domain.identifier..")
                        .andShould().haveSimpleNameEndingWith("Identifier")
                        .andShould(beRecordOrEnum())
                        .because("un identifiant s'appelle XxxIdentifier, sans abréviation"))
                .and(noClasses().should().beAnnotatedWith(org.jmolecules.ddd.annotation.AggregateRoot.class)
                        .orShould().beAnnotatedWith(org.jmolecules.ddd.annotation.Entity.class)
                        .orShould().beAnnotatedWith(org.jmolecules.ddd.annotation.ValueObject.class)
                        .orShould().beAnnotatedWith(org.jmolecules.ddd.annotation.Identity.class)
                        .because("le domaine implémente les types jMolecules, pas leurs annotations"));
    }

    /**
     * Aucun I/O ni modèle de lecture dans un agrégat : ni port ({@code application/port/}), ni type de {@code domain/query/} dans l'état d'une
     * racine ou d'une entité, ni port en paramètre d'un handler de commande, sauf un port annoté
     * {@code @AggregatePort} (interne au service et synchrone, injecté par Axon).
     */
    public static ArchRule aggregatesDoNoIo() {
        return classes().that().areAssignableTo(Entity.class).and().areNotInterfaces()
                .should(new ArchCondition<>("hold no port nor query model, and inject no port but an @AggregatePort in a command handler") {
                    @Override
                    public void check(JavaClass type, ConditionEvents events) {
                        for (JavaField field : type.getFields()) {
                            field.getAllInvolvedRawTypes().stream().filter(JoutioArchitectureRules::isPortOrQuery)
                                    .forEach(raw -> events.add(SimpleConditionEvent.violated(field,
                                            field.getFullName() + " holds " + raw.getName())));
                        }
                        Stream.<JavaCodeUnit>concat(type.getMethods().stream(), type.getConstructors().stream())
                                .filter(unit -> unit.isAnnotatedWith(CommandHandler.class))
                                .forEach(unit -> unit.getRawParameterTypes().stream()
                                        .filter(raw -> raw.getPackageName().contains(".application.port."))
                                        .filter(raw -> !raw.isAnnotatedWith(AGGREGATE_PORT))
                                        .forEach(raw -> events.add(SimpleConditionEvent.violated(unit,
                                                unit.getFullName() + " injects " + raw.getName()))));
                    }
                });
    }

    /** Toute commande du domaine est une {@link Command} jMolecules. */
    public static ArchRule commands() {
        return classes().that().resideInAPackage("com.joutio.*.domain.command..").and().areRecords()
                .should().beAnnotatedWith(Command.class)
                .because("une commande se déclare comme telle")
                .allowEmptyShould(true);
    }

    /**
     * {@code domain/model} ne contient que des concepts : des value objects (records {@link ValueObject}), des enums,
     * et les constantes {@code XxxRules}.
     */
    public static ArchRule valueObjects() {
        return classes().that().resideInAPackage("com.joutio.*.domain.model..").and().areTopLevelClasses()
                .should(beValueObjectEnumOrRules())
                .because("un concept du domaine est un value object nommé")
                .allowEmptyShould(true);
    }

    /**
     * L'état d'une racine ou d'une entité est fait de concepts : ni {@code String} ni {@code Map}. Une commande ou un
     * événement ne porte pas de {@code Map} : une collection métier a son value object ({@code TopicTitles}…).
     */
    public static ArchRule conceptsOverPrimitives() {
        return CompositeArchRule.of(noFields().that().areDeclaredInClassesThat().areAssignableTo(Entity.class)
                        .and().areNotStatic()
                        .should().haveRawType(String.class).orShould().haveRawType(Map.class)
                        .because("l'état d'un agrégat est fait de value objects")
                        .allowEmptyShould(true))
                .and(noFields().that().areDeclaredInClassesThat().resideInAnyPackage("com.joutio.*.domain.command..",
                                "com.joutio.*.domain.event..")
                        .and().areNotStatic()
                        .should().haveRawType(Map.class)
                        .because("une collection métier a son value object")
                        .allowEmptyShould(true));
    }

    /** Un service de l'application (règle partagée entre agrégats, compteurs) est un {@code @Service} jMolecules. */
    public static ArchRule domainServices() {
        return classes().that().resideInAPackage("com.joutio.*.application.service..").and().areTopLevelClasses()
                .and().areNotInterfaces()
                .should().beAnnotatedWith(Service.class)
                .allowEmptyShould(true);
    }

    /**
     * Un adaptateur entrant (tâche planifiée, contrôleur, écouteur) est un {@code @PrimaryAdapter} ; ses records de
     * requête et de réponse n'en sont pas.
     */
    public static ArchRule primaryAdapters() {
        return classes().that().resideInAPackage("com.joutio.*.infrastructure.in..").and().areTopLevelClasses()
                .and().areNotInterfaces().and().areNotRecords()
                .should().beAnnotatedWith(PrimaryAdapter.class)
                .allowEmptyShould(true);
    }

    /** Tout événement du domaine est un {@link DomainEvent} jMolecules. */
    public static ArchRule domainEvents() {
        return classes().that().resideInAPackage("com.joutio.*.domain.event..").and().areRecords()
                .should().beAssignableTo(DomainEvent.class)
                .allowEmptyShould(true);
    }

    /**
     * Les ports vivent dans l'application ({@code application/port/in}, {@code application/port/out}) : entrants
     * {@code @PrimaryPort}, sortants {@code @SecondaryPort}.
     */
    public static ArchRule ports() {
        return CompositeArchRule.of(classes().that().resideInAPackage("com.joutio.*.application.port.in..")
                        .and().areInterfaces().should().beAnnotatedWith(PrimaryPort.class).allowEmptyShould(true))
                .and(classes().that().resideInAPackage("com.joutio.*.application.port.out..")
                        .and().areInterfaces().should().beAnnotatedWith(SecondaryPort.class).allowEmptyShould(true));
    }

    /** Une classe concrète qui implémente un port sortant est un {@code @SecondaryAdapter}. */
    public static ArchRule secondaryAdapters() {
        return classes().that(implementSecondaryPort()).should().beAnnotatedWith(SecondaryAdapter.class)
                .allowEmptyShould(true);
    }

    private static ArchCondition<JavaClass> beRecordOrEnum() {
        return new ArchCondition<>("be a record or an enum") {
            @Override
            public void check(JavaClass type, ConditionEvents events) {
                if (!type.isRecord() && !type.isEnum()) {
                    events.add(SimpleConditionEvent.violated(type, type.getName() + " is neither a record nor an enum"));
                }
            }
        };
    }

    private static ArchCondition<JavaClass> beValueObjectEnumOrRules() {
        return new ArchCondition<>("be a ValueObject record, an enum or XxxRules constants") {
            @Override
            public void check(JavaClass type, ConditionEvents events) {
                boolean valueObject = type.isRecord() && type.isAssignableTo(ValueObject.class);
                boolean rules = type.getSimpleName().endsWith("Rules") && !type.isRecord();
                if (!valueObject && !type.isEnum() && !rules) {
                    events.add(SimpleConditionEvent.violated(type, type.getName()
                            + " is neither a ValueObject record, an enum nor XxxRules constants"));
                }
            }
        };
    }

    private static boolean isPortOrQuery(JavaClass raw) {
        String pkg = raw.getPackageName();
        return pkg.startsWith("com.joutio.") && (pkg.contains(".application.port.") || pkg.endsWith(".domain.query")
                || pkg.contains(".domain.query."));
    }

    private static DescribedPredicate<JavaClass> frameworkOutsideSearch() {
        return DescribedPredicate.describe("Spring or JPA", type -> {
            String name = type.getName();
            return name.startsWith("org.springframework.") || name.startsWith("jakarta.persistence.");
        });
    }

    private static DescribedPredicate<JavaClass> implementSecondaryPort() {
        return DescribedPredicate.describe("implement a @SecondaryPort", type -> !type.isInterface()
                && !type.getModifiers().contains(com.tngtech.archunit.core.domain.JavaModifier.ABSTRACT)
                && type.getAllRawInterfaces().stream().anyMatch(i -> i.isAnnotatedWith(SecondaryPort.class)));
    }
}
