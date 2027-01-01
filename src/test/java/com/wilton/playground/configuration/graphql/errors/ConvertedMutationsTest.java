package com.wilton.playground.configuration.graphql.errors;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.wilton.playground.integration.AbstractIntegrationTest;
import graphql.schema.GraphQLFieldDefinition;
import graphql.schema.GraphQLInterfaceType;
import graphql.schema.GraphQLNamedType;
import graphql.schema.GraphQLObjectType;
import graphql.schema.GraphQLTypeUtil;
import graphql.schema.GraphQLUnionType;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.execution.GraphQlSource;
import org.springframework.stereotype.Controller;
import org.springframework.util.ClassUtils;

@Tag("conventions")
class ConvertedMutationsTest extends AbstractIntegrationTest {

    private static final Set<String> REFUSALS = Set.of("RefusedError", "InputError", "RateLimitedError");

    private static final String A_REPEAT_GETS_THE_FIRST_ANSWER =
            "the database's unique constraint finds a repeat of the same request, which gets the first answer";

    private static final Map<String, String> MUTATIONS_THAT_CATCH = Map.of(
            "logGame", A_REPEAT_GETS_THE_FIRST_ANSWER,
            "createGroupChat", A_REPEAT_GETS_THE_FIRST_ANSWER,
            "createLeague", A_REPEAT_GETS_THE_FIRST_ANSWER,
            "createGroup", A_REPEAT_GETS_THE_FIRST_ANSWER,
            "createGameSeries", A_REPEAT_GETS_THE_FIRST_ANSWER,
            "createOrganization", A_REPEAT_GETS_THE_FIRST_ANSWER,
            "createSeason", A_REPEAT_GETS_THE_FIRST_ANSWER,
            "sendChatMessage", A_REPEAT_GETS_THE_FIRST_ANSWER);

    private static final Pattern ERROR_TYPE_NAME = Pattern.compile("\\w+Error\\b");

    @Autowired
    private GraphQlSource graphQlSource;

    @Test
    void everyListedMutationExists() {
        assertThat(mutations()).extracting(GraphQLFieldDefinition::getName).containsAll(UnconvertedMutations.NAMES);
    }

    @Test
    void everyConvertedMutation_answersRefusals() {
        assertThat(convertedMutations()).isNotEmpty();
        assertThat(convertedMutations().stream()
                        .filter(mutation -> !answersRefusals(mutation))
                        .map(GraphQLFieldDefinition::getName))
                .as("Convert these mutations: a union with RefusedError, and no error types but %s", REFUSALS)
                .isEmpty();
    }

    @Test
    void everyConvertedMutation_returnsObject() {
        Set<String> returningObject = methodsReturningObject();

        assertThat(convertedMutations().stream()
                        .map(GraphQLFieldDefinition::getName)
                        .filter(name -> !returningObject.contains(name)))
                .as("The interceptor skips a method that does not return Object")
                .isEmpty();
    }

    @Test
    void noConvertedMutation_namesAnErrorTypeInItsDescription() {
        assertThat(convertedMutations().stream()
                        .filter(mutation -> ERROR_TYPE_NAME
                                .matcher(mutation.getDescription())
                                .find())
                        .map(GraphQLFieldDefinition::getName))
                .as("Say in words what is refused: the union names the types")
                .isEmpty();
    }

    @Test
    void onlyTheListedConvertedMutations_catchAnything() {
        List<JavaMethod> converted = new ClassFileImporter()
                        .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                        .importPackages("com.wilton.playground")
                        .stream()
                        .flatMap(type -> type.getMethods().stream())
                        .filter(method -> isConvertedMutation(method) || isResolveUrl(method) || isSaveStats(method))
                        .toList();

        assertThat(converted).filteredOn(this::isConvertedMutation).isNotEmpty();
        assertThat(converted).filteredOn(this::isResolveUrl).hasSize(1);
        assertThat(converted).filteredOn(ConvertedMutationsTest::isSaveStats).hasSize(1);
        assertThat(converted)
                .filteredOn(ConvertedMutationsTest::catchesAnything)
                .extracting(JavaMethod::getName)
                .as("The interceptor answers and logs refusals: do not catch in a converted mutation,"
                        + " or list it in MUTATIONS_THAT_CATCH with its reason")
                .containsExactlyInAnyOrderElementsOf(MUTATIONS_THAT_CATCH.keySet());
    }

    private static boolean catchesAnything(JavaMethod method) {
        return method.getTryCatchBlocks().stream()
                .anyMatch(block -> !block.getCaughtThrowables().isEmpty());
    }

    private boolean isConvertedMutation(JavaMethod method) {
        return method.isAnnotatedWith(MutationMapping.class) && !UnconvertedMutations.NAMES.contains(method.getName());
    }

    private boolean isResolveUrl(JavaMethod method) {
        return method.isAnnotatedWith(QueryMapping.class) && method.getName().equals("resolveUrl");
    }

    private static boolean isSaveStats(JavaMethod method) {
        return method.getOwner().getSimpleName().equals("AbstractStatisticController")
                && method.getName().equals("saveStats");
    }

    private List<GraphQLFieldDefinition> mutations() {
        return graphQlSource.schema().getMutationType().getFieldDefinitions();
    }

    private List<GraphQLFieldDefinition> convertedMutations() {
        return mutations().stream()
                .filter(mutation -> !UnconvertedMutations.NAMES.contains(mutation.getName()))
                .toList();
    }

    private boolean answersRefusals(GraphQLFieldDefinition mutation) {
        if (!(GraphQLTypeUtil.unwrapAll(mutation.getType()) instanceof GraphQLUnionType union)) {
            return false;
        }
        Set<String> errors = union.getTypes().stream()
                .map(GraphQLNamedType::getName)
                .filter(errorTypes()::contains)
                .collect(Collectors.toSet());
        return errors.contains("RefusedError") && REFUSALS.containsAll(errors);
    }

    private Set<String> errorTypes() {
        GraphQLInterfaceType error =
                (GraphQLInterfaceType) graphQlSource.schema().getType("Error");
        return graphQlSource.schema().getImplementations(error).stream()
                .map(GraphQLObjectType::getName)
                .collect(Collectors.toSet());
    }

    private static Set<String> methodsReturningObject() {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Controller.class));
        return scanner.findCandidateComponents("com.wilton.playground").stream()
                .map(candidate -> ClassUtils.resolveClassName(candidate.getBeanClassName(), null))
                .flatMap(controller -> Arrays.stream(controller.getDeclaredMethods()))
                .filter(method -> method.isAnnotationPresent(MutationMapping.class))
                .filter(method -> method.getReturnType() == Object.class)
                .map(Method::getName)
                .collect(Collectors.toSet());
    }
}
