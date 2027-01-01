package com.wilton.playground;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.wilton.playground.common.test.SampleRecords;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

@Tag("conventions")
class AfterCommitWorkConventionsTest {

    private static final JavaClasses MAIN = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.wilton.playground");

    private static final JsonMapper JSON = JsonMapper.builder()
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
            .build();

    private static final Map<String, String> SAFE_TO_RUN_TWICE = safeToRunTwice();

    private static final Set<String> SEND_LIVE_EVENTS_ONLY = Set.of(
            "com.wilton.playground.core.service.impl.GameEventPublisherImpl",
            "com.wilton.playground.notification.service.ChatEventPublisher",
            "com.wilton.playground.notification.service.NotificationEventPublisher");

    private static Map<String, String> safeToRunTwice() {
        Map<String, String> reasons = new HashMap<>();
        String oncePerCause =
                "gives each notification the event's id as its causeId; NotificationPublisher skips what is"
                        + " written, and notification_cause_uq refuses it when two run at once";
        for (String event : List.of(
                "GameForfeitedEvent",
                "GameIssueReportedEvent",
                "GameResultConfirmedEvent",
                "GameResultDisputedEvent",
                "GameResultReopenedEvent",
                "GameResultReportedEvent",
                "GameScheduledEvent",
                "InvitationSentEvent",
                "LeagueArchivedEvent",
                "MembershipChanged",
                "NameTaken",
                "SeasonGamesChangedEvent",
                "SeasonStatusChangedEvent",
                "TeamPlayerChanged",
                "TeamsCopiedEvent")) {
            reasons.put("LeagueNotificationFanoutListener(" + event + ")", oncePerCause);
        }
        for (String event : List.of(
                "AddedToGameNotificationEvent",
                "AnswersChangedEvent",
                "AthleteCannotComeEvent",
                "GameCancelledEvent",
                "GameInvitationNotificationEvent",
                "GameMovedEvent",
                "GameReminderDueEvent",
                "GameResumedEvent",
                "GameStartedEvent",
                "GamesChangedEvent",
                "PlaceFreeEvent")) {
            reasons.put("CoreEventNotificationListener(" + event + ")", oncePerCause);
        }
        for (String event : List.of(
                "BulkFollowRequestApprovedEvent",
                "FollowRequestApprovedEvent",
                "FollowRequestReceivedEvent",
                "NewFollowerEvent")) {
            reasons.put("UserEventNotificationListener(" + event + ")", oncePerCause);
        }
        reasons.put("ReportDecidedListener(ReportDecidedEvent)", oncePerCause);
        reasons.put(
                "UserEventNotificationListener(FollowRequestCancelledEvent)",
                "deletes the notification of that one request, never of a later one");
        reasons.put(
                "BulkFollowEventListener(AcceptAllFollowRequestsEvent)",
                "approves the requests that are still pending, after checking the account again");
        reasons.put(
                "StoredFileRemovalListener(StoredFileRemovedEvent)",
                "removing a file that is gone succeeds, and a key is never used again");
        reasons.put(
                "StoredFileRemovalListener(UnfinishedUploadRemovedEvent)",
                "aborting an upload that is over succeeds, and so does removing a file that is gone");
        return Map.copyOf(reasons);
    }

    @Test
    void everyAfterCommitListenerIsKnownToBeSafeToRunTwice() {
        assertThat(afterCommitListeners().map(AfterCommitWorkConventionsTest::nameOf))
                .as("AfterCommitRetrier runs a listener again when it failed or the server stopped, so it may run twice"
                        + " for one event, and later than a newer event. Make a new listener safe for both (a"
                        + " notification takes the event's id as its causeId), then add it to SAFE_TO_RUN_TWICE with"
                        + " the reason. Delete the entry of a listener that is gone")
                .containsExactlyInAnyOrderElementsOf(SAFE_TO_RUN_TWICE.keySet());
    }

    @ParameterizedTest
    @MethodSource("afterCommitEvents")
    void everyAfterCommitEventCanBeReadBack(Class<?> eventType) {
        assertThat(eventType).as("an event is a record").matches(Class::isRecord);
        Object event = SampleRecords.sample(eventType);

        assertThat(JSON.readValue(JSON.writeValueAsString(event), eventType))
                .as("A listener is run again with the event read from event_publication, so its JSON must give the"
                        + " same event back")
                .isEqualTo(event);
    }

    @Test
    void workAfterACommitIsAListener() {
        Set<String> registering = MAIN.stream()
                .flatMap(type -> type.getMethodCallsFromSelf().stream())
                .filter(call -> call.getTargetOwner().isEquivalentTo(TransactionSynchronizationManager.class)
                        && call.getName().equals("registerSynchronization"))
                .map(call -> call.getOriginOwner().getName())
                .collect(Collectors.toSet());

        assertThat(registering)
                .as("Work registered with TransactionSynchronizationManager is lost when it fails. Publish an event and"
                        + " do the work in an @ApplicationModuleListener, which is run again. Only a live event, which"
                        + " a page reads again when it reconnects, may be lost")
                .containsExactlyInAnyOrderElementsOf(SEND_LIVE_EVENTS_ONLY);
    }

    private static Stream<Class<?>> afterCommitEvents() {
        return afterCommitListeners().<Class<?>>map(method -> method.getParameterTypes()[0]);
    }

    private static Stream<Method> afterCommitListeners() {
        return MAIN.stream()
                .flatMap(type -> type.getMethods().stream())
                .filter(method -> method.isMetaAnnotatedWith(TransactionalEventListener.class))
                .map(JavaMethod::reflect)
                .filter(method -> AnnotatedElementUtils.findMergedAnnotation(method, TransactionalEventListener.class)
                                .phase()
                        == TransactionPhase.AFTER_COMMIT);
    }

    private static String nameOf(Method listener) {
        return listener.getDeclaringClass().getSimpleName() + "(" + listener.getParameterTypes()[0].getSimpleName()
                + ")";
    }
}
