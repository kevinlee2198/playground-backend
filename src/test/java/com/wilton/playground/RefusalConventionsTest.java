package com.wilton.playground;

import static java.util.Map.entry;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.wilton.playground.common.exception.DuplicateException;
import com.wilton.playground.common.exception.FullException;
import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.InputException;
import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.RateLimitedException;
import com.wilton.playground.common.exception.RefusedException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.SizeException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.exception.GameParentLockMismatchException;
import com.wilton.playground.core.exception.MapSearchFailedException;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.league.competition.service.SeasonQuestion;
import com.wilton.playground.league.shared.service.CommunityQuestion;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.resource.service.UploadNotArrivedException;
import com.wilton.playground.statistic.domain.StatSheet;
import com.wilton.playground.user.service.AccountNotRemovedException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

@Tag("conventions")
class RefusalConventionsTest {

    private static final JavaClasses MAIN = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.wilton.playground");

    private static final Set<String> CONVERTED_PACKAGES = Set.of(
            "com.wilton.playground.core.",
            "com.wilton.playground.notification.",
            "com.wilton.playground.resource.",
            "com.wilton.playground.statistic.",
            "com.wilton.playground.user.");

    private static final Set<String> CONVERTED_CLASSES_ELSEWHERE = Set.of(
            GameStatus.class.getName(),
            CommunityQuestion.class.getName(),
            SeasonQuestion.class.getName(),
            "com.wilton.playground.league.casual.service.impl.GroupServiceImpl",
            "com.wilton.playground.league.competition.service.impl.GameResultServiceImpl",
            "com.wilton.playground.league.competition.service.impl.LeagueServiceImpl",
            "com.wilton.playground.league.competition.service.impl.SeasonServiceImpl");

    private static final Map<String, String> REPORTS_OF_OUR_OWN_BUGS = Map.ofEntries(
            entry(
                    "GameController.games creates IllegalArgumentException",
                    "a query: the app asked for the distance order without a place"),
            entry(
                    "GameQuestion.<init> creates IllegalArgumentException",
                    "a query: a nonsense question is a bug of ours"),
            entry(
                    "ChatQuestion.<init> creates IllegalArgumentException",
                    "a query: a nonsense question is a bug of ours"),
            entry(
                    "CommunityQuestion.<init> creates IllegalArgumentException",
                    "a query: a nonsense question is a bug of ours"),
            entry(
                    "SeasonQuestion.<init> creates IllegalArgumentException",
                    "a query: a nonsense question is a bug of ours"),
            entry(
                    "UserQuestion.<init> creates IllegalArgumentException",
                    "a query: a nonsense question is a bug of ours"),
            entry(
                    "GameActionsImpl.require creates IllegalArgumentException",
                    "a caller asks without the parent lock for an action that an archive refuses"),
            entry(
                    "GuestController.guests creates IllegalArgumentException",
                    "a query: the app asked for a page size or a search text outside the limits"),
            entry(
                    "GuestController.decode creates IllegalArgumentException",
                    "a query: the app sent a cursor this server did not make"),
            entry(
                    "GuestServiceImpl.fetch creates IllegalArgumentException",
                    "a query: the app sent a cursor of another list"),
            entry(
                    "GameVisibilityAttributeMaps.requireEqTrue creates IllegalArgumentException",
                    "the policy compares link_access in a way this map does not know"),
            entry(
                    "GameMemberServiceImpl.transferOwnership creates IllegalStateException",
                    "every game has an owner row"),
            entry(
                    "UrlResolutionServiceImpl.<init> creates RuntimeException",
                    "the server cannot open a secure connection at all"),
            entry(
                    "GameRecordingServiceImpl.requireStoredRule creates IllegalStateException",
                    "the settings just saved have another format than the ones asked for"),
            entry(
                    "ChatRoomServiceImpl.lockCommunityChatRoom creates IllegalArgumentException",
                    "only the chat of a league or a group follows its members"),
            entry(
                    "PersonServiceImpl.getOwnPersons creates IllegalStateException",
                    "an account gets a person of its own when it is created"),
            entry(
                    "ResourceServiceImpl.generateDownloadUrl creates IllegalStateException",
                    "the type of a stored file was checked before it was saved"),
            entry(
                    "ResourceServiceImpl.getCurrentByOwners creates IllegalArgumentException",
                    "a caller asked for the one current file of a purpose that keeps several"),
            entry(
                    "StoredFileRemovalListener.remove creates IllegalStateException",
                    "nobody waits for it: it runs after the commit, and failing is how it is run again"),
            entry(
                    "UploadTargetGuards.<init> creates IllegalStateException",
                    "the server does not start: a purpose has no guard, or two"),
            entry(
                    "UploadTargetGuards.forPurpose creates IllegalStateException",
                    "every purpose has a guard, or the server would not have started"),
            entry(
                    "UploadVerifier.clean creates IllegalStateException",
                    "the type of an upload was checked before it was saved"),
            entry(
                    "UploadVerifier.storeCleanPhoto creates UncheckedIOException",
                    "the server could not write its own temporary file: trying again is right"),
            entry(
                    "AbstractStatisticController.requireGameOrUserIds creates IllegalArgumentException",
                    "a query: the app asked for statistics without a game or a person"),
            entry(
                    "StatisticServiceImpl.visibleStats creates IllegalStateException",
                    "the policy answers a read of statistics with a condition it never sets"),
            entry(
                    "StatSheet.field creates IllegalArgumentException",
                    "the schema lets no other field through: one is missing in the sheet"),
            entry(
                    "StatisticSaver.save creates IllegalStateException",
                    "the request id was taken twice, but no save with it is stored"),
            entry(
                    "UserIcalTokenServiceImpl.getOrCreateIcalToken creates IllegalStateException",
                    "a token is stored right before it is read"),
            entry(
                    "PersonDisplayImpl.<init> creates IllegalStateException",
                    "the server does not start: the key for the handles is too short"),
            entry(
                    "PersonDisplayImpl.hiddenUserId creates IllegalStateException",
                    "every Java has the algorithm for the handles"));

    private static final Set<Class<?>> INTERNAL_FAULTS = Set.of(
            GameParentLockMismatchException.class,
            MapSearchFailedException.class,
            UploadNotArrivedException.class,
            AccountNotRemovedException.class);

    private static final Set<Class<?>> REFUSALS =
            Set.of(RefusedException.class, InputException.class, RateLimitedException.class);

    @Test
    void theScopeIsThePackages_andTheClassesElsewhere_andHoldsTheBodiesOfTheStatuses() {
        assertThat(convertedClasses().map(JavaClass::getName))
                .contains(
                        GameWriteGate.class.getName(),
                        ChatRoomService.class.getName(),
                        ResourceService.class.getName(),
                        StatSheet.class.getName())
                .containsAll(CONVERTED_CLASSES_ELSEWHERE);
        assertThat(convertedClasses()
                        .filter(type ->
                                type.isAssignableTo(GameStatus.class) && !type.isEquivalentTo(GameStatus.class)))
                .hasSameSizeAs(GameStatus.values());
    }

    @Test
    void nothingCreatesAnExceptionOfJavaOrALibrary() {
        assertThat(createdExceptions()
                        .filter(creation -> !isOurs(creation))
                        .filter(creation -> !creation.getTargetOwner().isEquivalentTo(MatchException.class))
                        .filter(creation -> !creation.getTargetOwner().isAssignableTo(AccessDeniedException.class))
                        .map(RefusalConventionsTest::describe)
                        .filter(creation -> !REPORTS_OF_OUR_OWN_BUGS.containsKey(creation)))
                .as("The person is told to try again for these: throw a named refusal or input error")
                .isEmpty();
    }

    @Test
    void everyExceptionOfOurs_isARefusalOrAnInternalFault() {
        List<JavaAccess<?>> ours =
                createdExceptions().filter(RefusalConventionsTest::isOurs).toList();

        assertThat(ours).isNotEmpty();
        assertThat(ours.stream()
                        .filter(creation -> REFUSALS.stream().noneMatch(creation.getTargetOwner()::isAssignableTo))
                        .filter(creation ->
                                INTERNAL_FAULTS.stream().noneMatch(creation.getTargetOwner()::isEquivalentTo))
                        .map(RefusalConventionsTest::describe))
                .as("The person is told to try again for these: extend RefusedException, InputException or"
                        + " RateLimitedException, or list it in INTERNAL_FAULTS if to try again is the right step")
                .isEmpty();
        assertThat(RefusedException.class)
                .isAssignableFrom(
                        ResourceNotFoundException.class,
                        WrongStateException.class,
                        InvalidRequestException.class,
                        FullException.class,
                        GameReadOnlyException.class);
        assertThat(InputException.class)
                .isAssignableFrom(DuplicateException.class, SizeException.class, InputNotAcceptedException.class);
    }

    private static Stream<JavaClass> convertedClasses() {
        return MAIN.stream()
                .filter(type -> CONVERTED_PACKAGES.stream().anyMatch(type.getName()::startsWith)
                        || CONVERTED_CLASSES_ELSEWHERE.stream().anyMatch(name -> isOrIsInside(type, name)));
    }

    private static boolean isOrIsInside(JavaClass type, String name) {
        return type.getName().equals(name) || type.getName().startsWith(name + "$");
    }

    private static Stream<JavaAccess<?>> createdExceptions() {
        return convertedClasses()
                .<JavaAccess<?>>flatMap(type -> Stream.concat(
                        type.getConstructorCallsFromSelf().stream(), type.getConstructorReferencesFromSelf().stream()))
                .filter(creation -> creation.getTargetOwner().isAssignableTo(Throwable.class))
                .filter(creation -> !isCallToSuper(creation))
                .filter(creation -> !creation.getOrigin().getName().equals("$deserializeLambda$"));
    }

    private static boolean isCallToSuper(JavaAccess<?> creation) {
        return creation.getOrigin().isConstructor()
                && creation.getOriginOwner()
                        .getRawSuperclass()
                        .filter(creation.getTargetOwner()::equals)
                        .isPresent();
    }

    private static boolean isOurs(JavaAccess<?> creation) {
        return creation.getTargetOwner().getName().startsWith("com.wilton.playground.");
    }

    private static String placeOf(JavaAccess<?> creation) {
        JavaClass owner = creation.getOriginOwner();
        return owner.getName().substring(owner.getPackageName().length() + 1) + "."
                + creation.getOrigin().getName();
    }

    private static String describe(JavaAccess<?> creation) {
        return placeOf(creation) + " creates " + creation.getTargetOwner().getSimpleName();
    }
}
