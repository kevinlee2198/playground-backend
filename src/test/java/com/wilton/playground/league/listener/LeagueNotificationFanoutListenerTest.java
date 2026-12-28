package com.wilton.playground.league.listener;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.test.SampleRecords;
import com.wilton.playground.core.service.dto.event.GameCancelledEvent;
import com.wilton.playground.league.casual.domain.GroupRole;
import com.wilton.playground.league.casual.event.GroupMembershipChangedEvent;
import com.wilton.playground.league.casual.event.WaitlistPromotedEvent;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.domain.SeasonStatus;
import com.wilton.playground.league.competition.event.GameForfeitedEvent;
import com.wilton.playground.league.competition.event.GameRescheduledEvent;
import com.wilton.playground.league.competition.event.GameResultConfirmedEvent;
import com.wilton.playground.league.competition.event.GameResultDisputedEvent;
import com.wilton.playground.league.competition.event.GameResultReportedEvent;
import com.wilton.playground.league.competition.event.GameResultVoidedEvent;
import com.wilton.playground.league.competition.event.GameScheduledEvent;
import com.wilton.playground.league.competition.event.LeagueArchivedEvent;
import com.wilton.playground.league.competition.event.LeagueMembershipChangedEvent;
import com.wilton.playground.league.competition.event.SeasonStatusChangedEvent;
import com.wilton.playground.league.shared.domain.GameIssueConcernType;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.event.GameIssueReportedEvent;
import com.wilton.playground.league.shared.event.InvitationAcceptedEvent;
import com.wilton.playground.league.shared.event.InvitationDeclinedEvent;
import com.wilton.playground.league.shared.event.InvitationSentEvent;
import com.wilton.playground.league.shared.event.InviteLinkRedeemedEvent;
import com.wilton.playground.league.shared.service.NotificationRecipients;
import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import java.lang.reflect.Method;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.modulith.events.ApplicationModuleListener;

class LeagueNotificationFanoutListenerTest {

    private static final Long GAME_ID = 200L;
    private static final Long LEAGUE_ID = 10L;
    private static final Long GROUP_ID = 11L;

    @Mock
    private NotificationRecipients recipients;

    @Mock
    private NotificationPublisher notificationPublisher;

    private LeagueNotificationFanoutListener listener;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        listener = new LeagueNotificationFanoutListener(recipients, notificationPublisher);
    }

    @Nested
    class Invitations {

        @Test
        void sent_toKnownUser_notifiesInvitee() {
            listener.on(new InvitationSentEvent(5L, OwnerType.LEAGUE, LEAGUE_ID, 42L, 1L));

            assertPublished(
                    NotificationTemplate.INVITATION_RECEIVED, Map.of(42L, Map.of("invitationId", 5L, "inviterId", 1L)));
        }

        @Test
        void sent_emailOnly_publishesNothing() {
            listener.on(new InvitationSentEvent(5L, OwnerType.LEAGUE, LEAGUE_ID, null, 1L));

            verifyNoInteractions(notificationPublisher);
        }

        @Test
        void accepted_notifiesInviter() {
            listener.on(new InvitationAcceptedEvent(5L, OwnerType.GROUP, GROUP_ID, 1L, 42L));

            assertPublished(
                    NotificationTemplate.INVITATION_ACCEPTED,
                    Map.of(1L, Map.of("invitationId", 5L, "accepterId", 42L)));
        }

        @Test
        void declined_notifiesInviter() {
            listener.on(new InvitationDeclinedEvent(5L, OwnerType.LEAGUE, LEAGUE_ID, 1L, 42L));

            assertPublished(
                    NotificationTemplate.INVITATION_DECLINED,
                    Map.of(1L, Map.of("invitationId", 5L, "declinerId", 42L)));
        }

        @Test
        void linkRedeemed_notifiesCreator() {
            listener.on(new InviteLinkRedeemedEvent(6L, OwnerType.LEAGUE, LEAGUE_ID, 1L, 42L));

            assertPublished(
                    NotificationTemplate.INVITE_LINK_REDEEMED,
                    Map.of(1L, Map.of("inviteLinkId", 6L, "redeemerId", 42L)));
        }

        @Test
        void linkRedeemedByItsCreator_publishesNothing() {
            listener.on(new InviteLinkRedeemedEvent(6L, OwnerType.LEAGUE, LEAGUE_ID, 1L, 1L));

            verifyNoInteractions(notificationPublisher);
        }
    }

    @Nested
    class Memberships {

        @Test
        void leagueAdd_notifiesNewMemberWithActor() {
            listener.on(new LeagueMembershipChangedEvent(
                    LEAGUE_ID,
                    List.of(new LeagueMembershipChangedEvent.MembershipAdded(42L, LeagueRole.MEMBER)),
                    List.of(),
                    List.of(),
                    1L));

            assertPublished(
                    NotificationTemplate.LEAGUE_MEMBER_ADDED,
                    Map.of(42L, Map.of("leagueId", LEAGUE_ID, "actorId", 1L)));
        }

        @Test
        void leagueCreation_creatorIsActor_publishesNothing() {
            listener.on(new LeagueMembershipChangedEvent(
                    LEAGUE_ID,
                    List.of(new LeagueMembershipChangedEvent.MembershipAdded(1L, LeagueRole.ADMIN)),
                    List.of(),
                    List.of(),
                    1L));

            verifyNoInteractions(notificationPublisher);
        }

        @Test
        void leagueRemove_notifiesRemovedMember() {
            listener.on(new LeagueMembershipChangedEvent(LEAGUE_ID, List.of(), List.of(42L), List.of(), 1L));

            assertPublished(
                    NotificationTemplate.LEAGUE_MEMBER_REMOVED,
                    Map.of(42L, Map.of("leagueId", LEAGUE_ID, "actorId", 1L)));
        }

        @Test
        void leagueLeave_selfActor_publishesNothing() {
            listener.on(new LeagueMembershipChangedEvent(LEAGUE_ID, List.of(), List.of(42L), List.of(), 42L));

            verifyNoInteractions(notificationPublisher);
        }

        @Test
        void roleChangeOnly_publishesNothing() {
            listener.on(new LeagueMembershipChangedEvent(
                    LEAGUE_ID,
                    List.of(),
                    List.of(),
                    List.of(new LeagueMembershipChangedEvent.RoleChange(42L, LeagueRole.ADMIN)),
                    1L));

            verifyNoInteractions(notificationPublisher);
        }

        @Test
        void nullActor_omitsActorKey() {
            listener.on(new LeagueMembershipChangedEvent(
                    LEAGUE_ID,
                    List.of(new LeagueMembershipChangedEvent.MembershipAdded(42L, LeagueRole.MEMBER)),
                    List.of(),
                    List.of(),
                    null));

            assertPublished(NotificationTemplate.LEAGUE_MEMBER_ADDED, Map.of(42L, Map.of("leagueId", LEAGUE_ID)));
        }

        @Test
        void groupAdd_notifiesNewMember() {
            listener.on(new GroupMembershipChangedEvent(
                    GROUP_ID,
                    List.of(new GroupMembershipChangedEvent.MembershipAdded(42L, GroupRole.MEMBER)),
                    List.of(),
                    List.of(),
                    1L));

            assertPublished(
                    NotificationTemplate.GROUP_MEMBER_ADDED, Map.of(42L, Map.of("groupId", GROUP_ID, "actorId", 1L)));
        }

        @Test
        void groupRemove_notifiesRemovedMember() {
            listener.on(new GroupMembershipChangedEvent(GROUP_ID, List.of(), List.of(42L), List.of(), 1L));

            assertPublished(
                    NotificationTemplate.GROUP_MEMBER_REMOVED, Map.of(42L, Map.of("groupId", GROUP_ID, "actorId", 1L)));
        }
    }

    @Nested
    class LeagueArchive {

        private static final Long ADMIN_ID = 1L;

        @Test
        void leagueArchived_notifiesEveryCurrentMemberButTheArchiver_once() {
            when(recipients.leagueMembers(LEAGUE_ID)).thenReturn(Set.of(ADMIN_ID, 2L, 3L));

            listener.on(new LeagueArchivedEvent(LEAGUE_ID, ADMIN_ID, 4));

            Map<String, Object> tokens = Map.of("leagueId", LEAGUE_ID, "actorId", ADMIN_ID, "cancelledGameCount", 4);
            assertPublished(NotificationTemplate.LEAGUE_ARCHIVED, Map.of(2L, tokens, 3L, tokens));
        }

        @Test
        void leagueArchived_onlyTheArchiverIsAMember_publishesNothing() {
            when(recipients.leagueMembers(LEAGUE_ID)).thenReturn(Set.of(ADMIN_ID));

            listener.on(new LeagueArchivedEvent(LEAGUE_ID, ADMIN_ID, 4));

            verifyNoInteractions(notificationPublisher);
        }

        @Test
        void leagueArchived_usesLeagueMembersNotGameRosters() {
            when(recipients.leagueMembers(LEAGUE_ID)).thenReturn(Set.of(ADMIN_ID, 2L));

            listener.on(new LeagueArchivedEvent(LEAGUE_ID, ADMIN_ID, 4));

            verify(recipients).leagueMembers(LEAGUE_ID);
            verify(recipients, never()).gameRosters(any());
        }
    }

    @Nested
    class SeasonAndSchedule {

        @Test
        void seasonStatusChanged_notifiesLeagueMembersExceptChanger() {
            when(recipients.leagueMembers(LEAGUE_ID)).thenReturn(Set.of(1L, 2L, 3L));

            listener.on(new SeasonStatusChangedEvent(3L, LEAGUE_ID, SeasonStatus.ACTIVE, SeasonStatus.COMPLETED, 1L));

            Map<String, Object> tokens = Map.of("seasonId", 3L, "previousStatus", "ACTIVE", "newStatus", "COMPLETED");
            assertPublished(NotificationTemplate.SEASON_STATUS_CHANGED, Map.of(2L, tokens, 3L, tokens));
        }

        @Test
        void scheduled_notifiesRostersExceptScheduler() {
            when(recipients.gameRosters(GAME_ID)).thenReturn(Set.of(1L, 2L, 3L));

            listener.on(new GameScheduledEvent(GAME_ID, LEAGUE_ID, 3L, 1L));

            Map<String, Object> tokens = Map.of("gameId", GAME_ID);
            assertPublished(NotificationTemplate.GAME_SCHEDULED, Map.of(2L, tokens, 3L, tokens));
        }

        @Test
        void rescheduled_carriesPreviousStartDate() {
            when(recipients.gameRosters(GAME_ID)).thenReturn(Set.of(2L));

            listener.on(new GameRescheduledEvent(
                    GAME_ID,
                    LEAGUE_ID,
                    Instant.parse("2026-05-01T18:00:00Z"),
                    Instant.parse("2026-05-02T18:00:00Z"),
                    1L));

            assertPublished(
                    NotificationTemplate.GAME_RESCHEDULED,
                    Map.of(2L, Map.of("gameId", GAME_ID, "previousStartDate", "2026-05-01T18:00:00Z")));
        }

        @Test
        void onCoreGameCancelled_leagueGame_notifiesRostersMinusActor() {
            when(recipients.gameRosters(GAME_ID)).thenReturn(Set.of(1L, 2L));

            listener.on(new GameCancelledEvent(GAME_ID, LEAGUE_ID, null, 1L, "rain"));

            assertPublished(NotificationTemplate.GAME_CANCELLED, Map.of(2L, Map.of("gameId", GAME_ID)));
        }

        @Test
        void onCoreGameCancelled_nonLeagueGame_publishesNothing() {
            listener.on(new GameCancelledEvent(GAME_ID, null, GROUP_ID, 1L, null));

            verifyNoInteractions(recipients, notificationPublisher);
        }

        @Test
        void forfeited_notifiesRostersAndCaptainsDeduped() {
            when(recipients.gameRosters(GAME_ID)).thenReturn(Set.of(2L, 3L));
            when(recipients.gameCaptains(GAME_ID)).thenReturn(Set.of(3L, 7L));

            listener.on(new GameForfeitedEvent(GAME_ID, LEAGUE_ID, 300L, 1L));

            Map<String, Object> tokens = Map.of("gameId", GAME_ID);
            assertPublished(NotificationTemplate.GAME_FORFEITED, Map.of(2L, tokens, 3L, tokens, 7L, tokens));
        }

        @Test
        void emptyRoster_publishesNothing() {
            when(recipients.gameRosters(GAME_ID)).thenReturn(Set.of());

            listener.on(new GameCancelledEvent(GAME_ID, LEAGUE_ID, null, 1L, null));

            verify(notificationPublisher, never()).publish(anyList());
        }
    }

    @Nested
    class Waitlist {

        @Test
        void promotedBeforeMaterialization_hasNoGameKey() {
            listener.on(new WaitlistPromotedEvent(8L, LocalDate.of(2026, 6, 2), 42L, null));

            assertPublished(
                    NotificationTemplate.RSVP_WAITLIST_PROMOTED,
                    Map.of(42L, Map.of("seriesId", 8L, "occurrenceDate", "2026-06-02")));
        }

        @Test
        void promotedAfterMaterialization_carriesGame() {
            listener.on(new WaitlistPromotedEvent(8L, LocalDate.of(2026, 6, 2), 42L, GAME_ID));

            assertPublished(
                    NotificationTemplate.RSVP_WAITLIST_PROMOTED,
                    Map.of(42L, Map.of("seriesId", 8L, "occurrenceDate", "2026-06-02", "gameId", GAME_ID)));
        }
    }

    @Nested
    class IssuesAndResults {

        @Test
        void issueOnLeagueGame_notifiesLeagueAdminsAndGameManagersExceptReporter() {
            when(recipients.leagueAdmins(LEAGUE_ID)).thenReturn(Set.of(1L, 42L));
            when(recipients.gameManagers(GAME_ID)).thenReturn(Set.of(1L, 5L));

            listener.on(new GameIssueReportedEvent(
                    GAME_ID, LEAGUE_ID, null, 42L, GameIssueConcernType.INCORRECT_SCORE, "21-19"));

            Map<String, Object> tokens =
                    Map.of("gameId", GAME_ID, "reporterId", 42L, "concernType", "INCORRECT_SCORE", "note", "21-19");
            assertPublished(NotificationTemplate.GAME_ISSUE_REPORTED, Map.of(1L, tokens, 5L, tokens));
            verify(recipients, never()).groupAdmins(any());
        }

        @Test
        void issueOnGroupGame_notifiesGroupAdmins_andOmitsMissingNote() {
            when(recipients.groupAdmins(GROUP_ID)).thenReturn(Set.of(4L));
            when(recipients.gameManagers(GAME_ID)).thenReturn(Set.of());

            listener.on(new GameIssueReportedEvent(GAME_ID, null, GROUP_ID, 42L, GameIssueConcernType.CONDUCT, null));

            assertPublished(
                    NotificationTemplate.GAME_ISSUE_REPORTED,
                    Map.of(4L, Map.of("gameId", GAME_ID, "reporterId", 42L, "concernType", "CONDUCT")));
            verify(recipients, never()).leagueAdmins(any());
        }

        @Test
        void issueOnStandaloneGame_notifiesOnlyGameManagers() {
            when(recipients.gameManagers(GAME_ID)).thenReturn(Set.of(5L));

            listener.on(new GameIssueReportedEvent(GAME_ID, null, null, 42L, GameIssueConcernType.OTHER, null));

            assertPublished(
                    NotificationTemplate.GAME_ISSUE_REPORTED,
                    Map.of(5L, Map.of("gameId", GAME_ID, "reporterId", 42L, "concernType", "OTHER")));
            verify(recipients, never()).leagueAdmins(any());
            verify(recipients, never()).groupAdmins(any());
        }

        @Test
        void resultReportedByCaptain_notifiesOnlyTheOpposingCaptain() {
            when(recipients.gameCaptains(GAME_ID)).thenReturn(Set.of(7L, 8L));

            listener.on(new GameResultReportedEvent(GAME_ID, GAME_ID, LEAGUE_ID, 7L));

            assertPublished(
                    NotificationTemplate.GAME_RESULT_REPORTED, Map.of(8L, Map.of("gameId", GAME_ID, "reporterId", 7L)));
        }

        @Test
        void resultReportedByNonCaptain_notifiesBothCaptains() {
            when(recipients.gameCaptains(GAME_ID)).thenReturn(Set.of(7L, 8L));

            listener.on(new GameResultReportedEvent(GAME_ID, GAME_ID, LEAGUE_ID, 1L));

            Map<String, Object> tokens = Map.of("gameId", GAME_ID, "reporterId", 1L);
            assertPublished(NotificationTemplate.GAME_RESULT_REPORTED, Map.of(7L, tokens, 8L, tokens));
        }

        @Test
        void resultConfirmed_notifiesRostersAndLeagueAdminsDedupedExceptConfirmer() {
            when(recipients.gameRosters(GAME_ID)).thenReturn(Set.of(2L, 3L));
            when(recipients.leagueAdmins(LEAGUE_ID)).thenReturn(Set.of(1L, 3L));

            listener.on(new GameResultConfirmedEvent(GAME_ID, GAME_ID, LEAGUE_ID, 1L));

            Map<String, Object> tokens = Map.of("gameId", GAME_ID, "confirmerId", 1L);
            assertPublished(NotificationTemplate.GAME_RESULT_CONFIRMED, Map.of(2L, tokens, 3L, tokens));
        }

        @Test
        void onDisputed_notifiesReporterAndLeagueAdmins_minusActor() {
            when(recipients.leagueAdmins(LEAGUE_ID)).thenReturn(Set.of(1L, 9L));

            listener.on(new GameResultDisputedEvent(GAME_ID, LEAGUE_ID, 8L, 7L, "wrong score"));

            Map<String, Object> tokens = Map.of("gameId", GAME_ID, "disputedById", 8L, "note", "wrong score");
            assertPublished(NotificationTemplate.GAME_RESULT_DISPUTED, Map.of(7L, tokens, 1L, tokens, 9L, tokens));
        }

        @Test
        void onDisputed_actorIsAdmin_isExcludedAndReporterIsDeduped() {
            when(recipients.leagueAdmins(LEAGUE_ID)).thenReturn(Set.of(7L, 9L));

            listener.on(new GameResultDisputedEvent(GAME_ID, LEAGUE_ID, 9L, 7L, "wrong score"));

            assertPublished(
                    NotificationTemplate.GAME_RESULT_DISPUTED,
                    Map.of(7L, Map.of("gameId", GAME_ID, "disputedById", 9L, "note", "wrong score")));
        }

        @Test
        void onDisputed_withoutNote_omitsNoteToken() {
            when(recipients.leagueAdmins(LEAGUE_ID)).thenReturn(Set.of());

            listener.on(new GameResultDisputedEvent(GAME_ID, LEAGUE_ID, 8L, 7L, null));

            assertPublished(
                    NotificationTemplate.GAME_RESULT_DISPUTED,
                    Map.of(7L, Map.of("gameId", GAME_ID, "disputedById", 8L)));
        }

        @Test
        void onVoided_notifiesBothCaptains_minusActor() {
            when(recipients.gameCaptains(GAME_ID)).thenReturn(Set.of(7L, 8L));

            listener.on(new GameResultVoidedEvent(GAME_ID, LEAGUE_ID, 8L, "bad data", 100L, List.of(1L, 2L)));

            assertPublished(
                    NotificationTemplate.GAME_RESULT_VOIDED,
                    Map.of(7L, Map.of("gameId", GAME_ID, "voidedById", 8L, "reason", "bad data")));
        }
    }

    static Stream<Method> handlers() {
        return Arrays.stream(LeagueNotificationFanoutListener.class.getDeclaredMethods())
                .filter(method -> method.isAnnotationPresent(ApplicationModuleListener.class));
    }

    @ParameterizedTest
    @MethodSource("handlers")
    void everyNotificationCarriesTheIdOfItsEvent(Method handler) throws Exception {
        Set<Long> someone = Set.of(-1L);
        when(recipients.gameRosters(any())).thenReturn(someone);
        when(recipients.gameCaptains(any())).thenReturn(someone);
        when(recipients.gameManagers(any())).thenReturn(someone);
        when(recipients.leagueMembers(any())).thenReturn(someone);
        when(recipients.leagueAdmins(any())).thenReturn(someone);
        Class<?> eventType = handler.getParameterTypes()[0];
        Object event = SampleRecords.sample(eventType);

        handler.invoke(listener, event);

        ArgumentCaptor<List<CreateNotificationRequest>> published = ArgumentCaptor.captor();
        verify(notificationPublisher).publish(published.capture());
        assertThat(published.getValue())
                .isNotEmpty()
                .extracting(CreateNotificationRequest::causeId)
                .containsOnly((UUID) eventType.getMethod("eventId").invoke(event));
    }

    @SuppressWarnings("unchecked")
    private void assertPublished(NotificationTemplate template, Map<Long, Map<String, Object>> expected) {
        ArgumentCaptor<List<CreateNotificationRequest>> captor = ArgumentCaptor.forClass(List.class);
        verify(notificationPublisher).publish(captor.capture());
        assertThat(captor.getValue()).hasSize(expected.size());
        Map<Long, Map<String, Object>> actual = new HashMap<>();
        for (CreateNotificationRequest request : captor.getValue()) {
            assertThat(request.template()).isEqualTo(template);
            actual.put(request.recipientId(), request.tokenMap());
        }
        assertThat(actual).isEqualTo(expected);
    }
}
