package com.wilton.playground;

import static java.util.Map.entry;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaCall;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaCodeUnitAccess;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.user.controller.dto.HiddenUserGraphQLDto;
import com.wilton.playground.user.service.PersonDisplay;
import graphql.schema.GraphQLFieldDefinition;
import graphql.schema.GraphQLInterfaceType;
import graphql.schema.GraphQLNamedType;
import graphql.schema.GraphQLObjectType;
import graphql.schema.GraphQLSchema;
import graphql.schema.GraphQLTypeUtil;
import graphql.schema.GraphQLUnionType;
import graphql.schema.idl.SchemaParser;
import graphql.schema.idl.TypeDefinitionRegistry;
import graphql.schema.idl.UnExecutableSchemaGenerator;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;

@Tag("conventions")
class PlayersOfAGameConventionsTest {

    private static final Path SCHEMA_FILES = Path.of("src/main/resources/graphql");

    private static final Set<String> A_PERSON = Set.of("User", "GuestParticipant", "HiddenUser", "Person");

    private static final Map<String, String> FILLED_BY = Map.of(
            "GameAthlete.person", "GameSide.athletes",
            "Person.user", "GameSide.athletes");

    private static final Set<String> NOT_INSIDE_A_GAME =
            Set.of("User", "League", "Season", "Group", "GameSeries", "GameSeriesOccurrence");

    private static final Map<String, String> GIVE_SOMEBODY_ELSE = Map.ofEntries(
            entry("ViewerFollowingUsers.nodes", "whom the viewer follows; nobody follows across a block"),
            entry("GuestParticipant.addedBy", "who typed the guest in"),
            entry("GameRecording.recordedBy", "who saved the game"),
            entry("GameMember.user", "an owner or editor, for whoever manages the game"),
            entry("GameInvitation.inviter", "who invites"),
            entry("GameInvitation.invitee", "invited, not a player"),
            entry("GameResult.reportedBy", "who reported the result"),
            entry("GameResult.confirmedBy", "who confirmed the result"),
            entry("ImageMedia.addedBy", "who added the picture"),
            entry("LinkMedia.addedBy", "who added the link"),
            entry("VideoMedia.addedBy", "who added the video"));

    private static final Set<String> THE_DECISIONS = Set.of("inGame", "shown", "hides");

    private static final Map<String, String> ASK_ABOUT_A_BLOCK_THEMSELVES = Map.of(
            "PersonDisplay", "decides how a person is shown",
            "UserController", "a profile across a block is answered like a missing one",
            "LeagueNotificationController", "leaves out what somebody wrote, not who it is",
            "StatisticSaver", "refuses a save, shows nobody");

    private static final GraphQLSchema SCHEMA = schema();

    @Test
    void everyPersonInsideAGame_comesFromPersonDisplay_orIsListedAsSomebodyElse() {
        Set<String> personFields = personFieldsInsideAGame();
        Map<String, JavaMethod> resolvers = resolvers();

        assertThat(A_PERSON)
                .as("Types that stand for a person")
                .allSatisfy(name -> assertThat(SCHEMA.getObjectType(name)).isNotNull());
        assertThat(personFields)
                .as("GIVE_SOMEBODY_ELSE names only fields inside a Game that give a person")
                .containsAll(GIVE_SOMEBODY_ELSE.keySet());
        assertThat(personFields)
                .as("FILLED_BY names only fields inside a Game that give a person")
                .containsAll(FILLED_BY.keySet());
        assertThat(personFields)
                .filteredOn(field -> !GIVE_SOMEBODY_ELSE.containsKey(field))
                .filteredOn(field -> {
                    JavaMethod resolver = resolvers.getOrDefault(field, resolvers.get(FILLED_BY.get(field)));
                    return resolver == null || !asksPersonDisplay(resolver);
                })
                .as("Fields inside a Game that give a person without asking"
                        + " com.wilton.playground.user.service.PersonDisplay how the viewer is shown them. If it is a"
                        + " player, let the resolver ask, or name the resolver that filled the field in FILLED_BY;"
                        + " otherwise add it with the reason to GIVE_SOMEBODY_ELSE")
                .isEmpty();
    }

    @Test
    void nobodyElseDecidesByABlockHowAPersonIsShown() {
        assertThat(usersOf(access -> access.getTargetOwner().isAssignableTo(BlockedUserContext.class)
                        && (access.getName().equals("isBlocked")
                                || access.getName().equals("getBlockedUserIds") && isInAController(access))))
                .as("Ask com.wilton.playground.user.service.PersonDisplay how a person is shown. Add a class here only"
                        + " if it asks about a block for another reason")
                .containsExactlyInAnyOrderElementsOf(ASK_ABOUT_A_BLOCK_THEMSELVES.keySet());
        assertThat(usersOf(access -> access.getTargetOwner().isEquivalentTo(HiddenUserGraphQLDto.class)
                        && access.getName().equals("<init>")))
                .as("HiddenUsers makes a HiddenUser from the answer of PersonDisplay")
                .containsExactly("HiddenUsers");
    }

    private static boolean isInAController(JavaCodeUnitAccess<?> access) {
        return access.getOriginOwner().getPackageName().contains(".controller");
    }

    private static Set<String> usersOf(Predicate<JavaCodeUnitAccess<?>> matches) {
        return MainClasses.ALL.stream()
                .flatMap(MainClasses::callsAndReferencesFrom)
                .filter(matches)
                .map(access -> MainClasses.topLevelNameOf(access.getOriginOwner()))
                .collect(Collectors.toSet());
    }

    private static boolean asksPersonDisplay(JavaMethod resolver) {
        Deque<JavaCodeUnit> open = new ArrayDeque<>(List.of(resolver));
        Set<JavaCodeUnit> seen = new HashSet<>(open);
        while (!open.isEmpty()) {
            for (JavaCall<?> call : open.pop().getCallsFromSelf()) {
                if (call.getTargetOwner().isEquivalentTo(PersonDisplay.class)
                        && THE_DECISIONS.contains(call.getName())) {
                    return true;
                }
                call.getTarget().resolveMember().filter(seen::add).ifPresent(open::push);
            }
        }
        return false;
    }

    private static Map<String, JavaMethod> resolvers() {
        Map<String, JavaMethod> resolvers = new HashMap<>();
        MainClasses.ALL.stream()
                .flatMap(type -> type.getMethods().stream())
                .filter(method ->
                        method.isAnnotatedWith(BatchMapping.class) || method.isMetaAnnotatedWith(SchemaMapping.class))
                .forEach(method -> resolvers.put(fieldOf(method.reflect()), method));
        return resolvers;
    }

    private static String fieldOf(Method method) {
        BatchMapping batch = AnnotatedElementUtils.findMergedAnnotation(method, BatchMapping.class);
        if (batch != null) {
            return batch.typeName() + "." + (batch.field().isEmpty() ? method.getName() : batch.field());
        }
        SchemaMapping single = AnnotatedElementUtils.findMergedAnnotation(method, SchemaMapping.class);
        return single.typeName() + "." + (single.field().isEmpty() ? method.getName() : single.field());
    }

    private static Set<String> personFieldsInsideAGame() {
        Set<String> found = new TreeSet<>();
        Deque<GraphQLObjectType> open = new ArrayDeque<>(List.of(SCHEMA.getObjectType("Game")));
        Set<GraphQLObjectType> seen = new HashSet<>(open);
        while (!open.isEmpty()) {
            GraphQLObjectType type = open.pop();
            for (GraphQLFieldDefinition field : type.getFieldDefinitions()) {
                for (GraphQLObjectType given : objectTypesGivenBy(field)) {
                    if (A_PERSON.contains(given.getName())) {
                        found.add(type.getName() + "." + field.getName());
                    }
                    if (!NOT_INSIDE_A_GAME.contains(given.getName()) && seen.add(given)) {
                        open.push(given);
                    }
                }
            }
        }
        return found;
    }

    private static List<GraphQLObjectType> objectTypesGivenBy(GraphQLFieldDefinition field) {
        GraphQLNamedType type = GraphQLTypeUtil.unwrapAll(field.getType());
        return switch (type) {
            case GraphQLObjectType object -> List.of(object);
            case GraphQLInterfaceType anInterface -> SCHEMA.getImplementations(anInterface);
            case GraphQLUnionType union ->
                union.getTypes().stream().map(GraphQLObjectType.class::cast).toList();
            default -> List.of();
        };
    }

    private static GraphQLSchema schema() {
        TypeDefinitionRegistry types = new TypeDefinitionRegistry();
        try (Stream<Path> files = Files.walk(SCHEMA_FILES)) {
            files.filter(file -> file.toString().endsWith(".graphqls"))
                    .forEach(file -> types.merge(new SchemaParser().parse(file.toFile())));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return UnExecutableSchemaGenerator.makeUnExecutableSchema(types);
    }
}
