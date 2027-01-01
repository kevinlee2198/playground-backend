package com.wilton.playground.notification.controller.converter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.wilton.playground.core.domain.GameAnswer;
import com.wilton.playground.notification.controller.dto.AddedToGameNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.AthleteCannotComeNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameCancelledNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameForfeitedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameIssueReportedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameQuestionNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameReminderNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameRescheduledNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameResultConfirmedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameResultDisputedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameResultReopenedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameResultReportedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameResumedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameScheduledNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GamesChangedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.InvitationReceivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.LeagueArchivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.MemberJoinedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.MemberRemovedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.NameTakenNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.NotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.PlaceFreeNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.ReportDecidedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.SeasonStatusChangedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.TeamPlayerJoinedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.TeamPlayerLeftNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.YourAnswerChangedNotificationGraphQLDto;
import com.wilton.playground.notification.domain.Notification;
import com.wilton.playground.notification.domain.NotificationTemplate;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class NotificationToNotificationGraphQLDtoTest {

    private final NotificationToNotificationGraphQLDto converter = new NotificationToNotificationGraphQLDto();

    @Test
    void invitationReceived() {
        var dto = (InvitationReceivedNotificationGraphQLDto) convert(
                NotificationTemplate.INVITATION_RECEIVED, Map.of("invitationId", 5, "communityId", 9, "inviterId", 1));
        assertThat(dto.getInvitationId()).isEqualTo(5L);
        assertThat(dto.getCommunityId()).isEqualTo(9L);
        assertThat(dto.getInviterId()).isEqualTo(1L);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void reportDecided_saysWhetherSomethingWasDone(boolean actionTaken) {
        NotificationGraphQLDto dto = convert(NotificationTemplate.REPORT_DECIDED, Map.of("actionTaken", actionTaken));

        assertThat(((ReportDecidedNotificationGraphQLDto) dto).isActionTaken()).isEqualTo(actionTaken);
    }

    @Nested
    class Memberships {

        @Test
        void memberJoined() {
            var dto = (MemberJoinedNotificationGraphQLDto)
                    convert(NotificationTemplate.MEMBER_JOINED, Map.of("communityId", 9, "userId", 42));
            assertThat(dto.getCommunityId()).isEqualTo(9L);
            assertThat(dto.getUserId()).isEqualTo(42L);
        }

        @Test
        void nameTaken() {
            var dto = (NameTakenNotificationGraphQLDto)
                    convert(NotificationTemplate.NAME_TAKEN, Map.of("communityId", 9, "memberId", 7, "actorId", 42));
            assertThat(dto.getCommunityId()).isEqualTo(9L);
            assertThat(dto.getMemberId()).isEqualTo(7L);
            assertThat(dto.getActorId()).isEqualTo(42L);
        }

        @Test
        void memberRemoved_withActor() {
            var dto = (MemberRemovedNotificationGraphQLDto)
                    convert(NotificationTemplate.MEMBER_REMOVED, Map.of("communityId", 10, "actorId", 1));
            assertThat(dto.getCommunityId()).isEqualTo(10L);
            assertThat(dto.getActorId()).isEqualTo(1L);
        }

        @Test
        void memberRemoved_withoutActor_isNull() {
            var dto = (MemberRemovedNotificationGraphQLDto)
                    convert(NotificationTemplate.MEMBER_REMOVED, Map.of("communityId", 11));
            assertThat(dto.getCommunityId()).isEqualTo(11L);
            assertThat(dto.getActorId()).isNull();
        }

        @Test
        void teamPlayerJoinedAndLeft() {
            Map<String, Object> tokens = Map.of("teamPlayerId", 12, "actorId", 1);

            assertThat(List.of(
                            convert(NotificationTemplate.TEAM_PLAYER_JOINED, tokens),
                            convert(NotificationTemplate.TEAM_PLAYER_LEFT, tokens)))
                    .hasExactlyElementsOfTypes(
                            TeamPlayerJoinedNotificationGraphQLDto.class, TeamPlayerLeftNotificationGraphQLDto.class)
                    .extracting("teamPlayerId", "actorId")
                    .containsOnly(tuple(12L, 1L));
        }

        @Test
        void leagueArchived_mapsLeagueActorAndCount() {
            var dto = (LeagueArchivedNotificationGraphQLDto) convert(
                    NotificationTemplate.LEAGUE_ARCHIVED,
                    Map.of("leagueId", 10, "actorId", 1, "cancelledGameCount", 4));
            assertThat(dto.getLeagueId()).isEqualTo(10L);
            assertThat(dto.getActorId()).isEqualTo(1L);
            assertThat(dto.getCancelledGameCount()).isEqualTo(4);
        }

        @Test
        void leagueArchived_withoutCount_isZero() {
            var dto = (LeagueArchivedNotificationGraphQLDto)
                    convert(NotificationTemplate.LEAGUE_ARCHIVED, Map.of("leagueId", 10, "actorId", 1));
            assertThat(dto.getCancelledGameCount()).isZero();
        }
    }

    @Nested
    class SeasonsAndSchedule {

        @Test
        void seasonStatusChanged_carriesEnumNamesAsStrings() {
            var dto = (SeasonStatusChangedNotificationGraphQLDto) convert(
                    NotificationTemplate.SEASON_STATUS_CHANGED,
                    Map.of("seasonId", 3, "previousStatus", "ACTIVE", "newStatus", "COMPLETED"));
            assertThat(dto.getSeasonId()).isEqualTo(3L);
            assertThat(dto.getPreviousStatus()).isEqualTo("ACTIVE");
            assertThat(dto.getNewStatus()).isEqualTo("COMPLETED");
        }

        @Test
        void gameScheduled() {
            var dto = (GameScheduledNotificationGraphQLDto)
                    convert(NotificationTemplate.GAME_SCHEDULED, Map.of("gameId", 200));
            assertThat(dto.getGameId()).isEqualTo(200L);
        }

        @Test
        void gameRescheduled_parsesPreviousStartDate() {
            var dto = (GameRescheduledNotificationGraphQLDto) convert(
                    NotificationTemplate.GAME_RESCHEDULED,
                    Map.of("gameId", 200, "previousStartDate", "2026-05-01T18:00:00Z"));
            assertThat(dto.getGameId()).isEqualTo(200L);
            assertThat(dto.getPreviousStartDate()).isEqualTo(Instant.parse("2026-05-01T18:00:00Z"));
        }

        @Test
        void gameRescheduled_toAnotherPlaceOnly_hasNoPreviousStartDate() {
            var dto = (GameRescheduledNotificationGraphQLDto)
                    convert(NotificationTemplate.GAME_RESCHEDULED, Map.of("gameId", 200));
            assertThat(dto.getGameId()).isEqualTo(200L);
            assertThat(dto.getPreviousStartDate()).isNull();
        }

        @Test
        void gameCancelled() {
            var dto = (GameCancelledNotificationGraphQLDto)
                    convert(NotificationTemplate.GAME_CANCELLED, Map.of("gameId", 200));
            assertThat(dto.getGameId()).isEqualTo(200L);
        }

        @Test
        void gameResumed() {
            var dto = (GameResumedNotificationGraphQLDto)
                    convert(NotificationTemplate.GAME_RESUMED, Map.of("gameId", 200));
            assertThat(dto.getGameId()).isEqualTo(200L);
        }

        @Test
        void gamesChanged_readsSmallAndLargeIds() {
            var dto = (GamesChangedNotificationGraphQLDto) convert(
                    NotificationTemplate.GAMES_CHANGED, Map.of("groupId", 9, "gameIds", List.of(200, 3_000_000_000L)));
            assertThat(dto.getGroupId()).isEqualTo(9L);
            assertThat(dto.getGameIds()).containsExactly(200L, 3_000_000_000L);
        }

        @Test
        void yourAnswerChanged_bySomebodyOrByNobody() {
            var byAnAdmin = (YourAnswerChangedNotificationGraphQLDto) convert(
                    NotificationTemplate.YOUR_ANSWER_CHANGED,
                    Map.of("gameIds", List.of(200), "answer", "OUT", "changedById", 42));
            assertThat(byAnAdmin.getGameIds()).containsExactly(200L);
            assertThat(byAnAdmin.getAnswer()).isEqualTo(GameAnswer.OUT);
            assertThat(byAnAdmin.getChangedById()).isEqualTo(42L);

            var movedUp = (YourAnswerChangedNotificationGraphQLDto)
                    convert(NotificationTemplate.YOUR_ANSWER_CHANGED, Map.of("gameIds", List.of(200), "answer", "IN"));
            assertThat(movedUp.getChangedById()).isNull();
        }

        @Test
        void placeFree() {
            var dto = (PlaceFreeNotificationGraphQLDto) convert(NotificationTemplate.PLACE_FREE, Map.of("gameId", 200));
            assertThat(dto.getGameId()).isEqualTo(200L);
        }

        @Test
        void athleteCannotCome() {
            var dto = (AthleteCannotComeNotificationGraphQLDto)
                    convert(NotificationTemplate.ATHLETE_CANNOT_COME, Map.of("gameId", 200, "userId", 42));
            assertThat(dto.getGameId()).isEqualTo(200L);
            assertThat(dto.getUserId()).isEqualTo(42L);
        }

        @Test
        void gameForfeited() {
            var dto = (GameForfeitedNotificationGraphQLDto)
                    convert(NotificationTemplate.GAME_FORFEITED, Map.of("gameId", 200));
            assertThat(dto.getGameId()).isEqualTo(200L);
        }
    }

    @Nested
    class ScheduledReminders {

        @Test
        void gameQuestion() {
            var dto = (GameQuestionNotificationGraphQLDto)
                    convert(NotificationTemplate.GAME_QUESTION, Map.of("gameId", 200));
            assertThat(dto.getGameId()).isEqualTo(200L);
        }

        @Test
        void gameReminder() {
            var dto = (GameReminderNotificationGraphQLDto)
                    convert(NotificationTemplate.GAME_REMINDER, Map.of("gameId", 200));
            assertThat(dto.getGameId()).isEqualTo(200L);
        }
    }

    @Nested
    class IssuesAndResults {

        @Test
        void gameIssueReported_withNote() {
            var dto = (GameIssueReportedNotificationGraphQLDto) convert(
                    NotificationTemplate.GAME_ISSUE_REPORTED,
                    Map.of("gameId", 200, "reporterId", 42, "concernType", "INCORRECT_SCORE", "note", "21-19"));
            assertThat(dto.getGameId()).isEqualTo(200L);
            assertThat(dto.getReporterId()).isEqualTo(42L);
            assertThat(dto.getConcernType()).isEqualTo("INCORRECT_SCORE");
            assertThat(dto.getNote()).isEqualTo("21-19");
            assertThat(dto.getLeagueTeamId()).isNull();
        }

        @Test
        void gameIssueReported_aboutATeamThatCannotPlay_namesTheTeam() {
            var dto = (GameIssueReportedNotificationGraphQLDto) convert(
                    NotificationTemplate.GAME_ISSUE_REPORTED,
                    Map.of("gameId", 200, "reporterId", 42, "concernType", "TEAM_CANNOT_PLAY", "leagueTeamId", 60));
            assertThat(dto.getLeagueTeamId()).isEqualTo(60L);
        }

        @Test
        void gameIssueReported_withoutNote_isNull() {
            var dto = (GameIssueReportedNotificationGraphQLDto) convert(
                    NotificationTemplate.GAME_ISSUE_REPORTED,
                    Map.of("gameId", 200, "reporterId", 42, "concernType", "OTHER"));
            assertThat(dto.getNote()).isNull();
        }

        @Test
        void gameResultReported() {
            var dto = (GameResultReportedNotificationGraphQLDto)
                    convert(NotificationTemplate.GAME_RESULT_REPORTED, Map.of("gameId", 200, "reporterId", 42));
            assertThat(dto.getGameId()).isEqualTo(200L);
            assertThat(dto.getReporterId()).isEqualTo(42L);
        }

        @Test
        void gameResultConfirmed_acceptsLongValues() {
            var dto = (GameResultConfirmedNotificationGraphQLDto)
                    convert(NotificationTemplate.GAME_RESULT_CONFIRMED, Map.of("gameId", 200L, "confirmerId", 43L));
            assertThat(dto.getGameId()).isEqualTo(200L);
            assertThat(dto.getConfirmerId()).isEqualTo(43L);
        }

        @Test
        void gameResultDisputed_withNote() {
            var dto = (GameResultDisputedNotificationGraphQLDto) convert(
                    NotificationTemplate.GAME_RESULT_DISPUTED,
                    Map.of("gameId", 200, "disputedById", 43, "note", "wrong score"));
            assertThat(dto.getGameId()).isEqualTo(200L);
            assertThat(dto.getDisputedById()).isEqualTo(43L);
            assertThat(dto.getNote()).isEqualTo("wrong score");
        }

        @Test
        void gameResultDisputed_withoutNote_isNull() {
            var dto = (GameResultDisputedNotificationGraphQLDto)
                    convert(NotificationTemplate.GAME_RESULT_DISPUTED, Map.of("gameId", 200L, "disputedById", 43L));
            assertThat(dto.getNote()).isNull();
        }

        @Test
        void gameResultReopened() {
            var dto = (GameResultReopenedNotificationGraphQLDto) convert(
                    NotificationTemplate.GAME_RESULT_REOPENED,
                    Map.of("gameId", 200, "reopenedById", 43, "reason", "bad data"));
            assertThat(dto.getGameId()).isEqualTo(200L);
            assertThat(dto.getReopenedById()).isEqualTo(43L);
            assertThat(dto.getReason()).isEqualTo("bad data");
        }

        @Test
        void addedToGame_mapsGameIdAndActorId() {
            var dto = (AddedToGameNotificationGraphQLDto)
                    convert(NotificationTemplate.ADDED_TO_GAME, Map.of("gameId", 200, "actorId", 42L));
            assertThat(dto.getGameId()).isEqualTo(200L);
            assertThat(dto.getActorId()).isEqualTo(42L);
        }
    }

    @Test
    void commonFieldsAreCopied() {
        Notification source = notification(NotificationTemplate.GAME_SCHEDULED, Map.of("gameId", 200));
        source.setId(77L);
        source.setRead(true);

        NotificationGraphQLDto dto = converter.convert(source);

        assertThat(dto.getId()).isEqualTo(77L);
        assertThat(dto.isRead()).isTrue();
    }

    private NotificationGraphQLDto convert(NotificationTemplate template, Map<String, Object> tokenMap) {
        return converter.convert(notification(template, tokenMap));
    }

    private static Notification notification(NotificationTemplate template, Map<String, Object> tokenMap) {
        Notification n = new Notification();
        n.setId(1L);
        n.setTemplate(template);
        n.setTokenMap(new HashMap<>(tokenMap));
        return n;
    }
}
