package com.wilton.playground.league.listener;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.test.SampleRecords;
import com.wilton.playground.core.service.dto.event.GameForfeitedEvent;
import com.wilton.playground.core.service.dto.event.GameResultConfirmedEvent;
import com.wilton.playground.core.service.dto.event.GameResultDisputedEvent;
import com.wilton.playground.core.service.dto.event.GameResultReopenedEvent;
import com.wilton.playground.core.service.dto.event.GameResultReportedEvent;
import com.wilton.playground.league.competition.domain.SeasonStatus;
import com.wilton.playground.league.competition.event.GameScheduledEvent;
import com.wilton.playground.league.competition.event.LeagueArchivedEvent;
import com.wilton.playground.league.competition.event.SeasonStatusChangedEvent;
import com.wilton.playground.league.competition.event.TeamsCopiedEvent;
import com.wilton.playground.league.competition.event.TeamsCopiedEvent.CopiedPlayer;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.GameIssueConcernType;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.event.GameIssueReportedEvent;
import com.wilton.playground.league.shared.event.InvitationSentEvent;
import com.wilton.playground.league.shared.event.MembershipChanged;
import com.wilton.playground.league.shared.service.NotificationRecipients;
import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import java.lang.reflect.Method;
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
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.modulith.events.ApplicationModuleListener;

class LeagueNotificationFanoutListenerTest {

    private static final Long GAME_ID = 200L;
    private static final Long LEAGUE_ID = 10L;
    private static final Long GROUP_ID = 11L;
    private static final Long SIDE_ID = 300L;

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

    @Test
    void anInvitation_notifiesTheInvitee() {
        listener.on(new InvitationSentEvent(5L, LEAGUE_ID, 42L, 1L));

        assertPublished(
                NotificationTemplate.INVITATION_RECEIVED,
                Map.of(42L, Map.of("invitationId", 5L, "communityId", LEAGUE_ID, "inviterId", 1L)));
    }

    @Nested
    class Memberships {

        @ParameterizedTest
        @EnumSource(CommunityKind.class)
        void joined_notifiesWhoLetThemIn(CommunityKind kind) {
            when(recipients.whoeverRuns(LEAGUE_ID)).thenReturn(Set.of(1L, 2L));

            listener.on(joined(kind, LEAGUE_ID, 42L, 1L));

            assertPublished(
                    NotificationTemplate.MEMBER_JOINED, Map.of(1L, Map.of("communityId", LEAGUE_ID, "userId", 42L)));
        }

        @Test
        void whoStartedIt_isNotToldThatTheyJoined() {
            when(recipients.whoeverRuns(LEAGUE_ID)).thenReturn(Set.of(1L));

            listener.on(joined(CommunityKind.LEAGUE, LEAGUE_ID, 1L, 1L));

            verifyNoInteractions(notificationPublisher);
        }

        @ParameterizedTest
        @EnumSource(CommunityKind.class)
        void joined_publishesNothing_onceWhoLetThemInNoLongerRunsIt(CommunityKind kind) {
            when(recipients.whoeverRuns(LEAGUE_ID)).thenReturn(Set.of(2L));

            listener.on(joined(kind, LEAGUE_ID, 42L, 1L));

            verifyNoInteractions(notificationPublisher);
        }

        @ParameterizedTest
        @EnumSource(CommunityKind.class)
        void removed_notifiesThemWithTheActor(CommunityKind kind) {
            listener.on(ended(kind, LEAGUE_ID, 42L, 1L));

            assertPublished(
                    NotificationTemplate.MEMBER_REMOVED, Map.of(42L, Map.of("communityId", LEAGUE_ID, "actorId", 1L)));
        }

        @ParameterizedTest
        @EnumSource(CommunityKind.class)
        void left_selfActor_publishesNothing(CommunityKind kind) {
            listener.on(ended(kind, LEAGUE_ID, 42L, 42L));

            verifyNoInteractions(notificationPublisher);
        }

        @Test
        void roleChangeOnly_publishesNothing() {
            listener.on(new MembershipChanged(
                    CommunityKind.LEAGUE, LEAGUE_ID, 42L, MembershipRole.MEMBER, MembershipRole.ADMIN, 1L));

            verifyNoInteractions(notificationPublisher);
        }

        @Test
        void nullActor_omitsActorKey() {
            listener.on(ended(CommunityKind.LEAGUE, LEAGUE_ID, 42L, null));

            assertPublished(NotificationTemplate.MEMBER_REMOVED, Map.of(42L, Map.of("communityId", LEAGUE_ID)));
        }

        private static MembershipChanged joined(CommunityKind kind, Long communityId, Long userId, Long actorId) {
            return new MembershipChanged(kind, communityId, userId, null, MembershipRole.MEMBER, actorId);
        }

        private static MembershipChanged ended(CommunityKind kind, Long communityId, Long userId, Long actorId) {
            return new MembershipChanged(kind, communityId, userId, MembershipRole.MEMBER, null, actorId);
        }
    }

    @Nested
    class LeagueArchive {

        private static final Long ADMIN_ID = 1L;

        @Test
        void leagueArchived_notifiesEveryCurrentMemberButTheArchiver_once() {
            when(recipients.communityMembers(LEAGUE_ID)).thenReturn(Set.of(ADMIN_ID, 2L, 3L));

            listener.on(new LeagueArchivedEvent(LEAGUE_ID, ADMIN_ID, 4));

            Map<String, Object> tokens = Map.of("leagueId", LEAGUE_ID, "actorId", ADMIN_ID, "cancelledGameCount", 4);
            assertPublished(NotificationTemplate.LEAGUE_ARCHIVED, Map.of(2L, tokens, 3L, tokens));
        }

        @Test
        void leagueArchived_onlyTheArchiverIsAMember_publishesNothing() {
            when(recipients.communityMembers(LEAGUE_ID)).thenReturn(Set.of(ADMIN_ID));

            listener.on(new LeagueArchivedEvent(LEAGUE_ID, ADMIN_ID, 4));

            verifyNoInteractions(notificationPublisher);
        }

        @Test
        void leagueArchived_usesLeagueMembersNotGameRosters() {
            when(recipients.communityMembers(LEAGUE_ID)).thenReturn(Set.of(ADMIN_ID, 2L));

            listener.on(new LeagueArchivedEvent(LEAGUE_ID, ADMIN_ID, 4));

            verify(recipients).communityMembers(LEAGUE_ID);
            verify(recipients, never()).gameRosters(any());
        }
    }

    @Nested
    class SeasonAndSchedule {

        @Test
        void seasonStatusChanged_notifiesLeagueMembersExceptChanger() {
            when(recipients.communityMembers(LEAGUE_ID)).thenReturn(Set.of(1L, 2L, 3L));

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
        void forfeited_notifiesRostersAndCaptainsDeduped() {
            when(recipients.gameRosters(GAME_ID)).thenReturn(Set.of(2L, 3L));
            when(recipients.gameCaptains(GAME_ID)).thenReturn(Set.of(3L, 7L));

            listener.on(new GameForfeitedEvent(GAME_ID, LEAGUE_ID, 1L));

            Map<String, Object> tokens = Map.of("gameId", GAME_ID);
            assertPublished(NotificationTemplate.GAME_FORFEITED, Map.of(2L, tokens, 3L, tokens, 7L, tokens));
        }

        @Test
        void emptyRoster_publishesNothing() {
            when(recipients.gameRosters(GAME_ID)).thenReturn(Set.of());

            listener.on(new GameScheduledEvent(GAME_ID, LEAGUE_ID, 3L, 1L));

            verify(notificationPublisher, never()).publish(anyList());
        }
    }

    @Nested
    class IssuesAndResults {

        @Test
        void issueOnLeagueGame_notifiesLeagueAdminsAndGameManagersExceptReporter() {
            when(recipients.communityAdmins(LEAGUE_ID)).thenReturn(Set.of(1L, 42L));
            when(recipients.gameManagers(GAME_ID)).thenReturn(Set.of(1L, 5L));

            listener.on(issue(LEAGUE_ID, null, GameIssueConcernType.INCORRECT_SCORE, null, "21-19"));

            Map<String, Object> tokens =
                    Map.of("gameId", GAME_ID, "reporterId", 42L, "concernType", "INCORRECT_SCORE", "note", "21-19");
            assertPublished(NotificationTemplate.GAME_ISSUE_REPORTED, Map.of(1L, tokens, 5L, tokens));
        }

        @Test
        void issueOnGroupGame_notifiesGroupAdmins_andOmitsMissingNote() {
            when(recipients.communityAdmins(GROUP_ID)).thenReturn(Set.of(4L));
            when(recipients.gameManagers(GAME_ID)).thenReturn(Set.of());

            listener.on(issue(null, GROUP_ID, GameIssueConcernType.CONDUCT, null, null));

            assertPublished(
                    NotificationTemplate.GAME_ISSUE_REPORTED,
                    Map.of(4L, Map.of("gameId", GAME_ID, "reporterId", 42L, "concernType", "CONDUCT")));
        }

        @Test
        void issueOnStandaloneGame_notifiesOnlyGameManagers() {
            when(recipients.gameManagers(GAME_ID)).thenReturn(Set.of(5L));

            listener.on(issue(null, null, GameIssueConcernType.OTHER, null, null));

            assertPublished(
                    NotificationTemplate.GAME_ISSUE_REPORTED,
                    Map.of(5L, Map.of("gameId", GAME_ID, "reporterId", 42L, "concernType", "OTHER")));
            verify(recipients, never()).communityAdmins(any());
        }

        @Test
        void aTeamThatCannotPlay_isToldToWhoeverRunsTheLeagueAndTheOtherCaptain_notToTheGamesEditors() {
            when(recipients.whoeverRuns(LEAGUE_ID)).thenReturn(Set.of(1L, 2L));
            when(recipients.gameCaptains(GAME_ID)).thenReturn(Set.of(2L, 3L, 42L));
            when(recipients.gameManagers(GAME_ID)).thenReturn(Set.of(5L));

            listener.on(issue(LEAGUE_ID, null, GameIssueConcernType.TEAM_CANNOT_PLAY, 60L, null));

            Map<String, Object> tokens = Map.of(
                    "gameId", GAME_ID, "reporterId", 42L, "concernType", "TEAM_CANNOT_PLAY", "leagueTeamId", 60L);
            assertPublished(NotificationTemplate.GAME_ISSUE_REPORTED, Map.of(1L, tokens, 2L, tokens, 3L, tokens));
        }

        private static GameIssueReportedEvent issue(
                Long leagueId, Long groupId, GameIssueConcernType concernType, Long leagueTeamId, String note) {
            return new GameIssueReportedEvent(
                    UUID.randomUUID(), GAME_ID, leagueId, groupId, 42L, concernType, leagueTeamId, note);
        }

        @Test
        void aSentResult_goesToTheOtherCaptainOnly() {
            when(recipients.captainsWhoMayConfirm(GAME_ID, SIDE_ID)).thenReturn(Set.of(8L));
            when(recipients.whoeverRuns(LEAGUE_ID)).thenReturn(Set.of(1L));

            listener.on(new GameResultReportedEvent(GAME_ID, LEAGUE_ID, 7L, SIDE_ID, false));

            assertPublished(
                    NotificationTemplate.GAME_RESULT_REPORTED, Map.of(8L, Map.of("gameId", GAME_ID, "reporterId", 7L)));
        }

        @Test
        void aSentResult_goesToTheAdmins_whenNoCaptainMayConfirmIt() {
            when(recipients.captainsWhoMayConfirm(GAME_ID, SIDE_ID)).thenReturn(Set.of());
            when(recipients.whoeverRuns(LEAGUE_ID)).thenReturn(Set.of(1L));

            listener.on(new GameResultReportedEvent(GAME_ID, LEAGUE_ID, 7L, SIDE_ID, false));

            assertPublished(
                    NotificationTemplate.GAME_RESULT_REPORTED, Map.of(1L, Map.of("gameId", GAME_ID, "reporterId", 7L)));
        }

        @Test
        void aResultSentAfterAnObjection_goesToTheOtherCaptainAndTheAdmins() {
            when(recipients.captainsWhoMayConfirm(GAME_ID, SIDE_ID)).thenReturn(Set.of(8L));
            when(recipients.whoeverRuns(LEAGUE_ID)).thenReturn(Set.of(1L));

            listener.on(new GameResultReportedEvent(GAME_ID, LEAGUE_ID, 7L, SIDE_ID, true));

            Map<String, Object> tokens = Map.of("gameId", GAME_ID, "reporterId", 7L);
            assertPublished(NotificationTemplate.GAME_RESULT_REPORTED, Map.of(1L, tokens, 8L, tokens));
        }

        @Test
        void aConfirmedResult_goesToRostersAndCaptains_exceptTheConfirmer() {
            when(recipients.gameRosters(GAME_ID)).thenReturn(Set.of(2L, 3L));
            when(recipients.gameCaptains(GAME_ID)).thenReturn(Set.of(1L, 3L, 7L));

            listener.on(new GameResultConfirmedEvent(GAME_ID, LEAGUE_ID, 1L));

            Map<String, Object> tokens = Map.of("gameId", GAME_ID, "confirmerId", 1L);
            assertPublished(NotificationTemplate.GAME_RESULT_CONFIRMED, Map.of(2L, tokens, 3L, tokens, 7L, tokens));
        }

        @Test
        void aResultThatNobodyConfirmed_namesNoConfirmer() {
            when(recipients.gameRosters(GAME_ID)).thenReturn(Set.of(2L));

            listener.on(new GameResultConfirmedEvent(GAME_ID, LEAGUE_ID, null));

            assertPublished(NotificationTemplate.GAME_RESULT_CONFIRMED, Map.of(2L, Map.of("gameId", GAME_ID)));
        }

        @Test
        void anObjection_goesToWhoSentIt_theirCaptainAndTheAdmins_andOnlyTheLastTwoReadTheNote() {
            when(recipients.whoeverRuns(LEAGUE_ID)).thenReturn(Set.of(1L));
            when(recipients.sideCaptains(GAME_ID, SIDE_ID)).thenReturn(Set.of(6L));

            listener.on(new GameResultDisputedEvent(GAME_ID, LEAGUE_ID, 8L, 7L, SIDE_ID, "wrong score"));

            Map<String, Object> withoutNote = Map.of("gameId", GAME_ID, "disputedById", 8L);
            Map<String, Object> withNote = Map.of("gameId", GAME_ID, "disputedById", 8L, "note", "wrong score");
            assertPublished(
                    NotificationTemplate.GAME_RESULT_DISPUTED, Map.of(7L, withoutNote, 6L, withNote, 1L, withNote));
        }

        @Test
        void aCaptainWhoSentTheScore_readsTheNote_andIsToldOnce() {
            when(recipients.whoeverRuns(LEAGUE_ID)).thenReturn(Set.of(8L));
            when(recipients.sideCaptains(GAME_ID, SIDE_ID)).thenReturn(Set.of(7L));

            listener.on(new GameResultDisputedEvent(GAME_ID, LEAGUE_ID, 8L, 7L, SIDE_ID, "wrong score"));

            assertPublished(
                    NotificationTemplate.GAME_RESULT_DISPUTED,
                    Map.of(7L, Map.of("gameId", GAME_ID, "disputedById", 8L, "note", "wrong score")));
        }

        @Test
        void aReopenedResult_goesToBothCaptains_minusActor() {
            when(recipients.gameRosters(GAME_ID)).thenReturn(Set.of(2L));
            when(recipients.gameCaptains(GAME_ID)).thenReturn(Set.of(7L, 8L));

            listener.on(new GameResultReopenedEvent(GAME_ID, LEAGUE_ID, 8L, "bad data", false));

            assertPublished(
                    NotificationTemplate.GAME_RESULT_REOPENED,
                    Map.of(7L, Map.of("gameId", GAME_ID, "reopenedById", 8L, "reason", "bad data")));
        }

        @Test
        void aResultReopenedWhileTheGameIsAhead_goesToTheRostersToo() {
            when(recipients.gameRosters(GAME_ID)).thenReturn(Set.of(2L));
            when(recipients.gameCaptains(GAME_ID)).thenReturn(Set.of(7L, 8L));

            listener.on(new GameResultReopenedEvent(GAME_ID, LEAGUE_ID, 8L, "bad data", true));

            Map<String, Object> tokens = Map.of("gameId", GAME_ID, "reopenedById", 8L, "reason", "bad data");
            assertPublished(NotificationTemplate.GAME_RESULT_REOPENED, Map.of(2L, tokens, 7L, tokens));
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
        when(recipients.sideCaptains(any(), any())).thenReturn(someone);
        when(recipients.captainsWhoMayConfirm(any(), any())).thenReturn(someone);
        when(recipients.gameManagers(any())).thenReturn(someone);
        when(recipients.communityMembers(any())).thenReturn(someone);
        when(recipients.communityAdmins(any())).thenReturn(someone);
        when(recipients.whoeverRuns(any())).thenReturn(someone);
        when(recipients.whoeverRunsTeam(any(), any())).thenReturn(someone);
        Class<?> eventType = handler.getParameterTypes()[0];
        Object event;
        if (eventType == MembershipChanged.class) {
            event = new MembershipChanged(CommunityKind.LEAGUE, LEAGUE_ID, -1L, MembershipRole.MEMBER, null, 1L);
        } else if (eventType == TeamsCopiedEvent.class) {
            event = new TeamsCopiedEvent(LEAGUE_ID, List.of(new CopiedPlayer(-1L, 5L)), 1L);
        } else {
            event = SampleRecords.sample(eventType);
        }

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
