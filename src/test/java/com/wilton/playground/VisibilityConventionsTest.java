package com.wilton.playground;

import static com.tngtech.archunit.base.DescribedPredicate.describe;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.TOP_LEVEL_CLASSES;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.containAnyMethodsThat;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.properties.CanBeAnnotated.Predicates.metaAnnotatedWith;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.lang.annotation.Annotation;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.annotation.Bean;
import org.springframework.context.event.EventListener;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.GraphQlExceptionHandler;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.annotation.Secured;
import org.springframework.security.access.prepost.PostAuthorize;
import org.springframework.security.access.prepost.PostFilter;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.access.prepost.PreFilter;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestMapping;

class VisibilityConventionsTest {

    private static final JavaClasses MAIN = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.wilton.playground");

    private static final Map<Class<?>, String> PUBLIC_WITH_A_REASON = Map.of();

    private static final Set<Class<? extends Annotation>> SPRING_ANNOTATIONS = Set.of(
            PreAuthorize.class,
            PostAuthorize.class,
            PreFilter.class,
            PostFilter.class,
            Secured.class,
            Transactional.class,
            EventListener.class,
            SchemaMapping.class,
            BatchMapping.class,
            GraphQlExceptionHandler.class,
            ExceptionHandler.class,
            RequestMapping.class,
            Bean.class,
            Scheduled.class,
            Async.class,
            Cacheable.class,
            CachePut.class,
            CacheEvict.class);

    private static final DescribedPredicate<JavaMethod> CARRY_A_SPRING_ANNOTATION = describe(
            "carry a Spring annotation", method -> SPRING_ANNOTATIONS.stream().anyMatch(method::isMetaAnnotatedWith));

    private static final DescribedPredicate<JavaClass> ARE_SPRING_BEANS_OR_THEIR_BASE_CLASSES = describe(
            "are Spring beans or their base classes",
            type -> type.isMetaAnnotatedWith(Component.class)
                    || type.getAllSubclasses().stream()
                            .anyMatch(subclass -> subclass.isMetaAnnotatedWith(Component.class)));

    private static final DescribedPredicate<JavaClass> IMPLEMENTATIONS =
            resideInAPackage("..service.impl").and(TOP_LEVEL_CLASSES);

    private static final DescribedPredicate<JavaClass> LISTENERS =
            containAnyMethodsThat(metaAnnotatedWith(EventListener.class)).and(TOP_LEVEL_CLASSES);

    private static final DescribedPredicate<JavaClass> ARE_NOT_LISTED_EXCEPTIONS = describe(
            "are not listed in PUBLIC_WITH_A_REASON",
            type -> PUBLIC_WITH_A_REASON.keySet().stream().noneMatch(type::isEquivalentTo));

    @Test
    void springCanInterceptEveryHandler() {
        methods()
                .that(CARRY_A_SPRING_ANNOTATION)
                .should()
                .bePublic()
                .andShould()
                .notBeFinal()
                .because("Spring's proxy cannot override a private or final method, so @PreAuthorize and"
                        + " @Transactional are skipped without an error: make the method public and not final"
                        + " (CLAUDE.md, \"Visibility\")")
                .check(MAIN);
    }

    @Test
    void springCanOverrideEveryBeanMethod() {
        methods()
                .that()
                .areNotStatic()
                .and()
                .areDeclaredInClassesThat(ARE_SPRING_BEANS_OR_THEIR_BASE_CLASSES)
                .should()
                .notBeFinal()
                .because("Spring's proxy cannot override a final method, so it runs on the proxy, without the bean's"
                        + " fields and without the @PreAuthorize or @Transactional of its class: delete \"final\""
                        + " (CLAUDE.md, \"Visibility\")")
                .check(MAIN);
    }

    @Test
    void implementationsAreHidden() {
        classes()
                .that(IMPLEMENTATIONS)
                .and(ARE_NOT_LISTED_EXCEPTIONS)
                .should()
                .notBePublic()
                .because("callers use the interface in the service package: delete \"public\", or move what others"
                        + " need up into the service package (CLAUDE.md, \"Visibility\")")
                .check(MAIN);
    }

    @Test
    void listenersAreHidden() {
        classes()
                .that(LISTENERS)
                .and(ARE_NOT_LISTED_EXCEPTIONS)
                .should()
                .notBePublic()
                .because("Spring finds a listener and nothing may name it: delete \"public\" (CLAUDE.md,"
                        + " \"Visibility\")")
                .check(MAIN);
    }

    @Test
    void everyListedExceptionIsStillNeeded() {
        List<String> stale = PUBLIC_WITH_A_REASON.keySet().stream()
                .map(MAIN::get)
                .filter(type -> !type.getModifiers().contains(JavaModifier.PUBLIC)
                        || !IMPLEMENTATIONS.or(LISTENERS).test(type))
                .map(JavaClass::getName)
                .toList();

        assertThat(stale)
                .as("These classes no longer break a rule: delete their entries from PUBLIC_WITH_A_REASON")
                .isEmpty();
    }
}
