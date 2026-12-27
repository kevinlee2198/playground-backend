package com.wilton.playground;

import static java.util.Map.entry;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.security.access.prepost.PreAuthorize;

@Tag("conventions")
class OperationAccessConventionsTest {

    private static final String SIGNED_IN = "isAuthenticated()";

    private static final Set<String> OPERATION_TYPES = Set.of("Query", "Mutation", "Subscription");

    private static final Map<String, String> OPEN_ON_PURPOSE = Map.ofEntries(
            entry("Query.game", "public games and share links; the game policy decides"),
            entry("Query.games", "the home page and public profiles; the game policy decides"),
            entry("Subscription.gameEvents", "the live game page; the game policy decides before every game event"),
            entry("Query.user", "public profiles; a private one keeps its hidden fields null"),
            entry("Query.searchUsers", "the search page; a private name is neither searched nor shown"),
            entry("Query.league", "public leagues; the league policy decides"),
            entry("Query.leagues", "finds public leagues only"),
            entry("Query.organization", "organizations are public"),
            entry("Query.organizations", "organizations are public"),
            entry("Query.resolveInvite", "the page an invite opens before signing in; the token decides"),
            entry("Query.baseballBattingStats", "statistics of games the visitor may see"),
            entry("Query.baseballFieldingStats", "statistics of games the visitor may see"),
            entry("Query.baseballPitchingStats", "statistics of games the visitor may see"),
            entry("Query.basketballStats", "statistics of games the visitor may see"),
            entry("Query.footballDefensiveStats", "statistics of games the visitor may see"),
            entry("Query.footballOffensiveStats", "statistics of games the visitor may see"),
            entry("Query.footballSpecialTeamsStats", "statistics of games the visitor may see"),
            entry("Query.pickleballStats", "statistics of games the visitor may see"),
            entry("Query.tennisStats", "statistics of games the visitor may see"),
            entry("Query.volleyballStats", "statistics of games the visitor may see"));

    private static final Map<String, String> TO_BE_DECIDED =
            Map.of("Query.group", "to be decided: only members get an answer, a visitor always gets null");

    private static final Map<String, Method> OPERATIONS = operations();

    @Test
    void everyOperation_asksForASignedInPerson_orIsListedAsOpen() {
        assertThat(OPERATIONS).containsKeys("Query.me", "Mutation.createGame", "Subscription.chatEvents");
        assertThat(OPERATIONS.keySet())
                .filteredOn(name -> isOpen(name) && !OPEN_ON_PURPOSE.containsKey(name))
                .filteredOn(name -> !TO_BE_DECIDED.containsKey(name))
                .as(
                        "Visitors who are not signed in can call these. Put @PreAuthorize(\"%1$s\") on the method, or"
                                + " \"%1$s and ...\" for a stricter rule. If visitors need it, add it with the reason to"
                                + " OPEN_ON_PURPOSE in %2$s, and let the service decide what a visitor sees",
                        SIGNED_IN, OperationAccessConventionsTest.class.getSimpleName())
                .isEmpty();
    }

    @Test
    void everyListedOperation_isStillOpen() {
        assertThat(Stream.of(OPEN_ON_PURPOSE, TO_BE_DECIDED).flatMap(list -> list.keySet().stream()))
                .doesNotHaveDuplicates()
                .filteredOn(name -> !isOpen(name))
                .as("These are gone, or ask for a signed-in person now: delete their entries")
                .isEmpty();
    }

    private static boolean isOpen(String name) {
        return OPERATIONS.containsKey(name) && !asksForASignedInPerson(OPERATIONS.get(name));
    }

    private static boolean asksForASignedInPerson(Method method) {
        PreAuthorize rule = AnnotatedElementUtils.findMergedAnnotation(method, PreAuthorize.class);
        return rule != null && (rule.value().equals(SIGNED_IN) || rule.value().startsWith(SIGNED_IN + " and "));
    }

    private static Map<String, Method> operations() {
        return new ClassFileImporter()
                        .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                        .importPackages("com.wilton.playground")
                        .stream()
                        .flatMap(type -> type.getMethods().stream())
                        .filter(method -> method.isMetaAnnotatedWith(SchemaMapping.class))
                        .map(JavaMethod::reflect)
                        .filter(method ->
                                OPERATION_TYPES.contains(mappingOf(method).typeName()))
                        .collect(Collectors.toMap(OperationAccessConventionsTest::nameOf, Function.identity()));
    }

    private static String nameOf(Method method) {
        SchemaMapping mapping = mappingOf(method);
        return mapping.typeName() + "." + (mapping.field().isEmpty() ? method.getName() : mapping.field());
    }

    private static SchemaMapping mappingOf(Method method) {
        return AnnotatedElementUtils.findMergedAnnotation(method, SchemaMapping.class);
    }
}
