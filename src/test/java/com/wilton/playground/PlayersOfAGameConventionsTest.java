package com.wilton.playground;

import static java.util.Map.entry;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaCall;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.user.controller.dto.HiddenUserGraphQLDto;
import com.wilton.playground.user.service.PersonDisplay;
import graphql.language.FieldDefinition;
import graphql.language.ImplementingTypeDefinition;
import graphql.language.ObjectTypeDefinition;
import graphql.language.TypeName;
import graphql.language.UnionTypeDefinition;
import graphql.schema.idl.SchemaParser;
import graphql.schema.idl.TypeDefinitionRegistry;
import graphql.schema.idl.TypeInfo;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Collection;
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

    private static final Path SCHEMA = Path.of("src/main/resources/graphql");

    private static final Set<String> A_PERSON = Set.of("User", "GuestParticipant", "HiddenUser");

    private static final Set<String> NOT_INSIDE_A_GAME =
            Set.of("User", "League", "Season", "Group", "GameSeries", "GameSeriesOccurrence");

    private static final Set<String> GIVE_A_PLAYER = Set.of(
            "TeamInstance.roster",
            "TeamInstance.guests",
            "IndividualParticipant.participant",
            "Game.selfRemovedUsers",
            "BaseballBattingStats.user",
            "BaseballFieldingStats.user",
            "BaseballPitchingStats.user",
            "BasketballStats.user",
            "FootballDefensiveStats.user",
            "FootballOffensiveStats.user",
            "FootballSpecialTeamsStats.user",
            "PickleballStats.user",
            "SoccerStats.user",
            "TennisStats.user",
            "VolleyballStats.user");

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

    private static final TypeDefinitionRegistry TYPES = types();

    @Test
    void everyPersonInsideAGame_isAPlayerFromPersonDisplay_orListedAsSomebodyElse() {
        Set<String> expected = new TreeSet<>(GIVE_A_PLAYER);
        expected.addAll(GIVE_SOMEBODY_ELSE.keySet());

        assertThat(personFieldsInsideAGame())
                .as("Fields inside a Game that give a person. If it is a player, let the resolver ask"
                        + " com.wilton.playground.user.service.PersonDisplay and add the field to GIVE_A_PLAYER;"
                        + " otherwise add it with the reason to GIVE_SOMEBODY_ELSE")
                .containsExactlyInAnyOrderElementsOf(expected);
    }

    @Test
    void everyFieldThatGivesAPlayer_asksPersonDisplay() {
        Map<String, JavaMethod> resolvers = resolvers();

        assertThat(GIVE_A_PLAYER)
                .filteredOn(field -> !resolvers.containsKey(field) || !asksPersonDisplay(resolvers.get(field)))
                .as("These give a player of a game without asking com.wilton.playground.user.service.PersonDisplay"
                        + " how the viewer is shown them")
                .isEmpty();
    }

    @Test
    void nobodyElseDecidesByABlockHowAPersonIsShown() {
        assertThat(callersOf(call -> call.getTargetOwner().isAssignableTo(BlockedUserContext.class)
                        && call.getName().equals("isBlocked")))
                .as("Ask com.wilton.playground.user.service.PersonDisplay how a person is shown. Add a class here only"
                        + " if it asks about a block for another reason")
                .containsExactlyInAnyOrderElementsOf(ASK_ABOUT_A_BLOCK_THEMSELVES.keySet());
        assertThat(callersOf(call -> call.getTargetOwner().isEquivalentTo(HiddenUserGraphQLDto.class)
                        && call.getName().equals("<init>")))
                .as("HiddenUsers makes a HiddenUser from the answer of PersonDisplay")
                .containsExactly("HiddenUsers");
    }

    private static Set<String> callersOf(Predicate<JavaCall<?>> matches) {
        return MainClasses.ALL.stream()
                .flatMap(type -> type.getCodeUnitCallsFromSelf().stream())
                .filter(matches)
                .map(call -> MainClasses.topLevelNameOf(call.getOriginOwner()))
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
        Deque<String> open = new ArrayDeque<>(List.of("Game"));
        Set<String> seen = new HashSet<>(open);
        while (!open.isEmpty()) {
            String type = open.pop();
            for (FieldDefinition field : fieldsOf(type)) {
                Set<String> given =
                        concreteTypesOf(TypeInfo.typeInfo(field.getType()).getName());
                if (given.stream().anyMatch(A_PERSON::contains)) {
                    found.add(type + "." + field.getName());
                }
                given.stream()
                        .filter(name -> !NOT_INSIDE_A_GAME.contains(name))
                        .filter(seen::add)
                        .forEach(open::push);
            }
        }
        return found;
    }

    private static Set<String> concreteTypesOf(String name) {
        if (TYPES.getTypeOrNull(name) instanceof UnionTypeDefinition union) {
            return union.getMemberTypes().stream()
                    .map(member -> ((TypeName) member).getName())
                    .collect(Collectors.toSet());
        }
        return TYPES.getTypes(ObjectTypeDefinition.class).stream()
                .filter(type -> type.getName().equals(name)
                        || type.getImplements().stream()
                                .anyMatch(
                                        parent -> ((TypeName) parent).getName().equals(name)))
                .map(ObjectTypeDefinition::getName)
                .collect(Collectors.toSet());
    }

    private static List<FieldDefinition> fieldsOf(String type) {
        return Stream.concat(
                        TYPES.getTypes(ObjectTypeDefinition.class).stream(),
                        TYPES.objectTypeExtensions().values().stream().flatMap(Collection::stream))
                .filter(definition -> definition.getName().equals(type))
                .map(ImplementingTypeDefinition::getFieldDefinitions)
                .<FieldDefinition>flatMap(Collection::stream)
                .toList();
    }

    private static TypeDefinitionRegistry types() {
        TypeDefinitionRegistry all = new TypeDefinitionRegistry();
        try (Stream<Path> files = Files.walk(SCHEMA)) {
            files.filter(file -> file.toString().endsWith(".graphqls"))
                    .forEach(file -> all.merge(new SchemaParser().parse(file.toFile())));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return all;
    }
}
