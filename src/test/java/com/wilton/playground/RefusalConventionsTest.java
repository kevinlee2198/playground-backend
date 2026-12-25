package com.wilton.playground;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.wilton.playground.common.exception.InputException;
import com.wilton.playground.common.exception.RateLimitedException;
import com.wilton.playground.common.exception.RefusedException;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.exception.AlreadyParticipantException;
import com.wilton.playground.core.exception.GameCompleteException;
import com.wilton.playground.core.exception.GameParentLockMismatchException;
import com.wilton.playground.core.exception.HiddenUserNotFoundException;
import com.wilton.playground.core.exception.InvalidInvitationStatusException;
import com.wilton.playground.core.exception.PlayerLeftGameException;
import com.wilton.playground.core.exception.PlayerNotAddableException;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.user.exception.UserBlockedException;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class RefusalConventionsTest {

    private static final JavaClasses MAIN = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.wilton.playground");

    private static final Set<String> CONVERTED = Set.of(
            "com.wilton.playground.core.controller.GameController",
            "com.wilton.playground.core.controller.GameInvitationController",
            "com.wilton.playground.core.controller.GameMemberController",
            "com.wilton.playground.core.controller.GameParticipantController",
            "com.wilton.playground.core.controller.GameRecordingController",
            "com.wilton.playground.core.service.impl.GameInvitationServiceImpl",
            "com.wilton.playground.core.service.impl.GameLifecycleServiceImpl",
            "com.wilton.playground.core.service.impl.GameMemberServiceImpl",
            "com.wilton.playground.core.service.impl.GameMetadataServiceImpl",
            "com.wilton.playground.core.service.impl.GameParticipantServiceImpl",
            "com.wilton.playground.core.service.impl.GameRecordingServiceImpl",
            "com.wilton.playground.core.service.impl.GameServiceImpl",
            "com.wilton.playground.core.service.impl.GameStartResolver",
            "com.wilton.playground.core.service.impl.ParticipantMetadataServiceImpl",
            "com.wilton.playground.core.service.impl.RosterResources",
            "com.wilton.playground.core.service.impl.UserRosterCommandsImpl",
            GameWriteGate.class.getName(),
            GameStatus.class.getName());

    private static final Set<String> REPORTS_OF_OUR_OWN_BUGS = Set.of(
            "GameController.games creates IllegalArgumentException",
            "GuestController.guests creates IllegalArgumentException",
            "GuestController.decode creates IllegalArgumentException",
            "UpdateGameInputGraphQLDtoToUpdateGameRequest.convertMetadataInput creates IllegalArgumentException",
            "GameVisibilityAttributeMaps.requireEqTrue creates IllegalArgumentException",
            "GameMemberServiceImpl.transferOwnership creates IllegalStateException",
            "GameRecordingServiceImpl.requireStoredRule creates IllegalStateException",
            "GuestServiceImpl.fetch creates IllegalArgumentException",
            "ParticipantMetadataServiceImpl.createIndividualMetadata creates UnsupportedOperationException",
            "ParticipantMetadataServiceImpl.updateIndividualMetadata creates UnsupportedOperationException",
            "RosterResources.assertAllPermitted creates IllegalArgumentException");

    private static final Set<Class<?>> INTERNAL_FAULTS = Set.of(GameParentLockMismatchException.class);

    private static final Set<Class<?>> REFUSALS =
            Set.of(RefusedException.class, InputException.class, RateLimitedException.class);

    @Test
    void theScopeHoldsEveryConvertedClass_andTheBodiesOfItsConstants() {
        assertThat(convertedClasses().map(JavaClass::getName)).containsAll(CONVERTED);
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
                        .filter(creation -> !REPORTS_OF_OUR_OWN_BUGS.contains(creation)))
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
                        + " RateLimitedException, or list a fault of ours in INTERNAL_FAULTS")
                .isEmpty();
        assertThat(RefusedException.class)
                .isAssignableFrom(
                        AlreadyParticipantException.class,
                        InvalidInvitationStatusException.class,
                        GameCompleteException.class,
                        PlayerLeftGameException.class,
                        PlayerNotAddableException.class,
                        HiddenUserNotFoundException.class,
                        UserBlockedException.class);
    }

    private static Stream<JavaClass> convertedClasses() {
        return MAIN.stream()
                .filter(type -> CONVERTED.stream()
                        .anyMatch(name ->
                                type.getName().equals(name) || type.getName().startsWith(name + "$")));
    }

    private static Stream<JavaAccess<?>> createdExceptions() {
        return convertedClasses()
                .<JavaAccess<?>>flatMap(type -> Stream.concat(
                        type.getConstructorCallsFromSelf().stream(), type.getConstructorReferencesFromSelf().stream()))
                .filter(creation -> creation.getTargetOwner().isAssignableTo(Throwable.class))
                .filter(creation -> !creation.getOrigin().getName().equals("$deserializeLambda$"));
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
