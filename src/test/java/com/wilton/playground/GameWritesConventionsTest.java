package com.wilton.playground;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnitAccess;
import com.tngtech.archunit.core.domain.JavaConstructor;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinTable;
import jakarta.persistence.Table;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.constantpool.Utf8Entry;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.core.support.AbstractRepositoryMetadata;

@Tag("conventions")
class GameWritesConventionsTest {

    private static final JavaClasses MAIN = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.wilton.playground");

    private static final String CORE = "com.wilton.playground.core.";

    private static final String REPOSITORIES = GameRepository.class.getPackageName();

    private static final String SPRING_DATA = "org.springframework.data";

    private static final Pattern WRITES_BY_NAME = Pattern.compile("(save|update|delete|remove|flush).*");

    private static final String TABLE_WITHOUT_AN_ENTITY = "game_revision";

    private static final Pattern WRITES_A_TABLE_OF_THE_CORE = Pattern.compile(
            "\\b(insert\\s+into|merge\\s+into|update(?=.*\\sset\\s)|delete\\s+from|delete(?=.*\\swhere\\s)"
                    + "|truncate(\\s+table)?)\\s+(only\\s+)?"
                    + "([\\w.]+\\.)?\"?(" + String.join("|", tablesAndEntitiesOfTheCore()) + ")\\b",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static final String THE_RIGHT_WAY = " Write a game only inside the core: add a method to a service in"
            + " com.wilton.playground.core.service that gets the game from GameWriteGate.lockForWrite, checks the"
            + " permission and makes the change, and call that method here. Do not add an entry to"
            + " WRITES_UNTIL_THE_CORE_DOES_THEM: that list only shrinks";

    private static final Map<String, Set<String>> WRITES_UNTIL_THE_CORE_DOES_THEM = Map.of(
            "moves a league's game, under the league's own lock. Goes when the core has one method that moves a game",
            Set.of(
                    "LeagueScheduleServiceImpl.rescheduleGame calls GameRepository.findWithLockById",
                    "LeagueScheduleServiceImpl.rescheduleGame calls Game.setStartDate",
                    "LeagueScheduleServiceImpl.rescheduleGame calls GameRepository.save",
                    "LeagueScheduleServiceImpl.rescheduleGame calls GameEventPublisher.pushGameChanged"),
            "copies a league team into its side of a game, under the league's own lock. Goes when a command of the core"
                    + " refreshes a side",
            Set.of(
                    "LeagueScheduleServiceImpl.refreshTeamInstanceFromTeam calls GameRepository.findWithLockById",
                    "LeagueScheduleServiceImpl.refreshTeamInstanceFromTeam calls TeamInstanceRepository.findWithLockById",
                    "LeagueScheduleServiceImpl.refreshTeamInstanceFromTeam calls TeamInstance.setName",
                    "LeagueScheduleServiceImpl.refreshTeamInstanceFromTeam calls TeamInstance.setColor",
                    "LeagueScheduleServiceImpl.refreshTeamInstanceFromTeam calls TeamInstance.setRoster",
                    "LeagueScheduleServiceImpl.refreshTeamInstanceFromTeam calls TeamInstanceRepository.save",
                    "LeagueScheduleServiceImpl.refreshTeamInstanceFromTeam calls GameEventPublisher.pushGameChanged"),
            "decides a game's result, which the league keeps, under the league's own lock. Goes when results move into"
                    + " the core",
            Set.of(
                    "LeagueScheduleServiceImpl.forfeitGame calls GameRepository.findWithLockById",
                    "LeagueScheduleServiceImpl.forfeitGame calls Game.setGameStatus",
                    "LeagueScheduleServiceImpl.forfeitGame calls GameRepository.save",
                    "LeagueScheduleServiceImpl.forfeitGame calls GameEventPublisher.pushGameChanged",
                    "GameResultServiceImpl.report calls GameRepository.findWithLockById",
                    "GameResultServiceImpl.report calls GameEventPublisher.pushGameChanged",
                    "GameResultServiceImpl.confirm calls GameRepository.findWithLockById",
                    "GameResultServiceImpl.dispute calls GameRepository.findWithLockById",
                    "GameResultServiceImpl.dispute calls GameEventPublisher.pushGameChanged",
                    "GameResultServiceImpl.voidResult calls GameRepository.findWithLockById"),
            "takes the games out of a season that is deleted, under the lock of the league and the season. Goes when a"
                    + " command of the core deletes a season's games",
            Set.of(
                    "SeasonServiceImpl.deleteSeason calls GameRepository.findWithLockBySeasonIdOrderByIdAsc",
                    "SeasonServiceImpl.deleteSeason calls GameEventPublisher.pushGameChanged"),
            "only locks, so that nobody joins or leaves the game while an answer to its date changes. Goes when answers"
                    + " are rewritten",
            Set.of(
                    "OccurrenceRsvpServiceImpl.withdrawFromOccurrence calls"
                            + " GameRepository.findWithLockBySourceSeriesIdAndSourceOccurrenceDate",
                    "OccurrenceRsvpServiceImpl.withdrawFromOccurrence calls"
                            + " IndividualParticipantRepository.findWithLockByGame_IdOrderByIdAsc",
                    "OccurrenceRsvpServiceImpl.withdrawFromOpenGames calls"
                            + " GameRepository.findWithLockByIdInOrderByIdAsc",
                    "OccurrenceRsvpServiceImpl.withdrawFromOpenGames calls"
                            + " IndividualParticipantRepository.findWithLockByGame_IdInOrderByIdAsc"));

    private static final Set<String> USE_THE_REPOSITORIES_UNTIL_A_SERVICE_ANSWERS = Set.of(
            "GameFromSeriesServiceImpl",
            "GameResultSchemaContributor",
            "GameResultServiceImpl",
            "GameSeriesServiceImpl",
            "GroupServiceImpl",
            "IcalFeedServiceImpl",
            "LeagueGameReadGate",
            "LeagueGameReminderServiceImpl",
            "LeagueScheduleServiceImpl",
            "LeagueTeamServiceImpl",
            "NotificationRecipients",
            "OccurrenceNotificationServiceImpl",
            "OccurrenceRsvpServiceImpl",
            "OwnerArchiveGate",
            "SeasonServiceImpl",
            "StandingRsvpServiceImpl");

    @Test
    void onlyTheCoreSavesDeletesOrLocksARowOfAGame() {
        assertThat(notListed(writesThroughARepository()))
                .as("These write or lock a row of a game without GameWriteGate.lockForWrite, so two changes can"
                        + " overwrite each other, wait for each other for ever, or change an archived game."
                        + THE_RIGHT_WAY
                        + ". If the line names CrudRepository or JpaRepository and the repository is not one of the"
                        + " core, write the method reference (repository::save) as a lambda, which says whose it is")
                .isEmpty();
    }

    @Test
    void onlyTheCoreChangesAnEntityOfAGame() {
        assertThat(notListed(changesOfAnEntity()))
                .as("These change an entity of the core. Hibernate writes a changed entity at the commit, even without"
                        + " save, so this is a write of a game without its lock." + THE_RIGHT_WAY)
                .isEmpty();
    }

    @Test
    void onlyTheCoreHasATextThatWritesATableOfAGame() {
        assertThat(notListed(textsThatWrite(outsideTheCore())))
                .as("These SQL or JPQL texts write a table of the core, without the game's lock and past the entities"
                        + " that Hibernate has loaded." + THE_RIGHT_WAY)
                .isEmpty();
    }

    @Test
    void onlyTheCoreSaysThatAGameChanged() {
        assertThat(notListed(announcements()))
                .as("These call pushGameChanged. The method of the core that changes a game also tells the open pages:"
                        + " if one is called here, delete this call; if the change is made here, it belongs in the"
                        + " core." + THE_RIGHT_WAY)
                .isEmpty();
    }

    @Test
    void noOtherClassReadsThroughTheRepositoriesOfTheCore() {
        assertThat(usersOfTheRepositories())
                .filteredOn(user -> !USE_THE_REPOSITORIES_UNTIL_A_SERVICE_ANSWERS.contains(user))
                .as("These classes use com.wilton.playground.core.repository, which belongs to the core. Ask a service"
                        + " in com.wilton.playground.core.service instead, and add a method there if none answers the"
                        + " question. Do not add the class to USE_THE_REPOSITORIES_UNTIL_A_SERVICE_ANSWERS: that list"
                        + " only shrinks")
                .isEmpty();
    }

    @Test
    void onlyTheCoreHasARepositoryForItsEntities() {
        assertThat(outsideTheCore()
                        .filter(type -> type.isAssignableTo(Repository.class))
                        .filter(type -> AbstractRepositoryMetadata.getMetadata(type.reflect())
                                .getDomainType()
                                .getName()
                                .startsWith(CORE))
                        .map(GameWritesConventionsTest::nameOf))
                .as("These repositories load and write entities of the core past its own repositories. Delete them and"
                        + " ask a service in com.wilton.playground.core.service, and add a method there if none"
                        + " answers the question")
                .isEmpty();
    }

    @Test
    void everyListedWriteIsStillThere() {
        Set<String> found = Stream.of(
                        writesThroughARepository(),
                        changesOfAnEntity(),
                        textsThatWrite(outsideTheCore()),
                        announcements())
                .flatMap(Set::stream)
                .collect(Collectors.toSet());

        assertThat(listedWrites())
                .filteredOn(write -> !found.contains(write))
                .as("The code no longer does these: delete their entries from WRITES_UNTIL_THE_CORE_DOES_THEM")
                .isEmpty();
    }

    @Test
    void everyListedUserOfTheRepositoriesIsStillOne() {
        Set<String> found = usersOfTheRepositories();

        assertThat(USE_THE_REPOSITORIES_UNTIL_A_SERVICE_ANSWERS)
                .filteredOn(user -> !found.contains(user))
                .as("These classes no longer use a repository of the core: delete their entries from"
                        + " USE_THE_REPOSITORIES_UNTIL_A_SERVICE_ANSWERS")
                .isEmpty();
    }

    @Test
    void theTextsThatTheCoreWritesWithAreFound() {
        assertThat(textsThatWrite(insideTheCore()))
                .as("No text outside the core writes a game today, so the texts inside it show that the search works")
                .anyMatch(text -> text.startsWith("GameRepository has the text \"UPDATE game SET"))
                .anyMatch(text -> text.startsWith("GameRepository has the text \"INSERT INTO game_revision"))
                .anyMatch(text ->
                        text.startsWith("TeamInstanceRepository has the text \"DELETE FROM team_instance_members"))
                .anyMatch(text -> text.startsWith("GameTagRepository has the text \"delete from GameTag"));
    }

    private static Set<String> writesThroughARepository() {
        return callsOutsideTheCore(call -> mayBeToARepositoryOfTheCore(call) && writesOrLocks(call));
    }

    private static boolean mayBeToARepositoryOfTheCore(JavaCodeUnitAccess<?> call) {
        return isInside(call.getTargetOwner(), REPOSITORIES)
                || isInside(call.getTargetOwner(), SPRING_DATA)
                        && usersOfTheRepositories().contains(topLevelNameOf(call.getOriginOwner()));
    }

    private static Set<String> changesOfAnEntity() {
        return callsOutsideTheCore(call -> isInside(call.getTargetOwner(), Game.class.getPackageName())
                && !call.getName().equals(JavaConstructor.CONSTRUCTOR_NAME)
                && call.getTarget().getRawReturnType().isEquivalentTo(void.class));
    }

    private static Set<String> announcements() {
        return callsOutsideTheCore(call -> call.getName().equals("pushGameChanged"));
    }

    private static Set<String> callsOutsideTheCore(Predicate<JavaCodeUnitAccess<?>> refused) {
        return outsideTheCore()
                .<JavaCodeUnitAccess<?>>flatMap(type -> Stream.concat(
                        type.getCodeUnitCallsFromSelf().stream(), type.getCodeUnitReferencesFromSelf().stream()))
                .filter(refused)
                .map(call -> nameOf(call.getOriginOwner()) + "."
                        + call.getOrigin().getName() + " calls " + nameOf(call.getTargetOwner()) + "." + call.getName())
                .collect(Collectors.toSet());
    }

    private static boolean writesOrLocks(JavaCodeUnitAccess<?> call) {
        return WRITES_BY_NAME.matcher(call.getName()).matches()
                || call.getTarget()
                        .resolveMember()
                        .filter(method -> method.isMetaAnnotatedWith(Modifying.class)
                                || method.isMetaAnnotatedWith(Lock.class)
                                || method.isAnnotatedWith(Query.class)
                                        && WRITES_A_TABLE_OF_THE_CORE
                                                .matcher(method.getAnnotationOfType(Query.class)
                                                        .value())
                                                .find())
                        .isPresent();
    }

    private static Set<String> textsThatWrite(Stream<JavaClass> types) {
        return types.flatMap(type -> constantTextsOf(type)
                        .filter(text -> WRITES_A_TABLE_OF_THE_CORE.matcher(text).find())
                        .map(text -> nameOf(type) + " has the text \"" + text + "\""))
                .collect(Collectors.toSet());
    }

    private static Stream<String> constantTextsOf(JavaClass type) {
        try (InputStream classFile =
                type.getSource().orElseThrow().getUri().toURL().openStream()) {
            return StreamSupport.stream(
                            ClassFile.of()
                                    .parse(classFile.readAllBytes())
                                    .constantPool()
                                    .spliterator(),
                            false)
                    .filter(Utf8Entry.class::isInstance)
                    .map(entry -> ((Utf8Entry) entry).stringValue());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Set<String> usersOfTheRepositories() {
        return outsideTheCore()
                .flatMap(type -> type.getDirectDependenciesFromSelf().stream())
                .filter(use -> isInside(use.getTargetClass().getBaseComponentType(), REPOSITORIES))
                .map(Dependency::getOriginClass)
                .map(GameWritesConventionsTest::topLevelNameOf)
                .collect(Collectors.toSet());
    }

    private static Set<String> tablesAndEntitiesOfTheCore() {
        Stream<String> ofEntities = insideTheCore()
                .filter(type -> type.isAnnotatedWith(Entity.class))
                .map(JavaClass::reflect)
                .flatMap(entity -> Stream.concat(
                        Stream.of(
                                entity.getSimpleName(),
                                entity.getAnnotation(Table.class).name()),
                        Stream.of(entity.getDeclaredFields())
                                .flatMap(field -> Stream.concat(
                                        Stream.of(field.getAnnotationsByType(JoinTable.class))
                                                .map(JoinTable::name),
                                        Stream.of(field.getAnnotationsByType(CollectionTable.class))
                                                .map(CollectionTable::name)))));
        return Stream.concat(ofEntities, Stream.of(TABLE_WITHOUT_AN_ENTITY)).collect(Collectors.toSet());
    }

    private static Set<String> notListed(Set<String> writes) {
        return writes.stream().filter(write -> !listedWrites().contains(write)).collect(Collectors.toSet());
    }

    private static Set<String> listedWrites() {
        return WRITES_UNTIL_THE_CORE_DOES_THEM.values().stream()
                .flatMap(Collection::stream)
                .collect(Collectors.toSet());
    }

    private static Stream<JavaClass> insideTheCore() {
        return MAIN.stream().filter(type -> type.getName().startsWith(CORE));
    }

    private static Stream<JavaClass> outsideTheCore() {
        return MAIN.stream().filter(type -> !type.getName().startsWith(CORE));
    }

    private static boolean isInside(JavaClass type, String packageName) {
        return type.getName().startsWith(packageName + ".");
    }

    private static String topLevelNameOf(JavaClass type) {
        return nameOf(type).split("\\$")[0];
    }

    private static String nameOf(JavaClass type) {
        return type.getName().substring(type.getPackageName().length() + 1);
    }
}
