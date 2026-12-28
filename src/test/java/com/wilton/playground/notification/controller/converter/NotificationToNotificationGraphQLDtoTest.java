package com.wilton.playground.notification.controller.converter;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.notification.controller.dto.AddedToGameNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameCancelledNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameForfeitedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameIssueReportedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameReminderNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameRescheduledNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameResultConfirmedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameResultDisputedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameResultReportedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameResultVoidedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameScheduledNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameSeriesOccurrenceReminderNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameSeriesOccurrenceUpcomingNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GroupMemberAddedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GroupMemberRemovedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.InvitationAcceptedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.InvitationDeclinedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.InvitationReceivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.InviteLinkRedeemedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.LeagueArchivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.LeagueMemberAddedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.LeagueMemberRemovedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.NotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.RsvpWaitlistPromotedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.SeasonStatusChangedNotificationGraphQLDto;
import com.wilton.playground.notification.domain.Notification;
import com.wilton.playground.notification.domain.NotificationTemplate;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Token-map → DTO mapping for the league notification templates (PR 11). The token-map keys asserted
 * here are the persisted contract written by {@code LeagueNotificationFanoutListener}. Values arrive
 * from JSONB as {@link Integer} or {@link Long}, so ids are built as Integer to mirror the read path.
 */
class NotificationToNotificationGraphQLDtoTest {

    private final NotificationToNotificationGraphQLDto converter = new NotificationToNotificationGraphQLDto();

    @Nested
    class Invitations {

        @Test
        void invitationReceived() {
            var dto = (InvitationReceivedNotificationGraphQLDto)
                    convert(NotificationTemplate.INVITATION_RECEIVED, Map.of("invitationId", 5, "inviterId", 1));
            assertThat(dto.getInvitationId()).isEqualTo(5L);
            assertThat(dto.getInviterId()).isEqualTo(1L);
        }

        @Test
        void invitationAccepted() {
            var dto = (InvitationAcceptedNotificationGraphQLDto)
                    convert(NotificationTemplate.INVITATION_ACCEPTED, Map.of("invitationId", 5, "accepterId", 42));
            assertThat(dto.getInvitationId()).isEqualTo(5L);
            assertThat(dto.getAccepterId()).isEqualTo(42L);
        }

        @Test
        void invitationDeclined() {
            var dto = (InvitationDeclinedNotificationGraphQLDto)
                    convert(NotificationTemplate.INVITATION_DECLINED, Map.of("invitationId", 5, "declinerId", 42));
            assertThat(dto.getInvitationId()).isEqualTo(5L);
            assertThat(dto.getDeclinerId()).isEqualTo(42L);
        }

        @Test
        void inviteLinkRedeemed() {
            var dto = (InviteLinkRedeemedNotificationGraphQLDto)
                    convert(NotificationTemplate.INVITE_LINK_REDEEMED, Map.of("inviteLinkId", 6, "redeemerId", 42));
            assertThat(dto.getInviteLinkId()).isEqualTo(6L);
            assertThat(dto.getRedeemerId()).isEqualTo(42L);
        }
    }

    @Nested
    class Memberships {

        @Test
        void leagueMemberAdded_withActor() {
            var dto = (LeagueMemberAddedNotificationGraphQLDto)
                    convert(NotificationTemplate.LEAGUE_MEMBER_ADDED, Map.of("leagueId", 10, "actorId", 1));
            assertThat(dto.getLeagueId()).isEqualTo(10L);
            assertThat(dto.getActorId()).isEqualTo(1L);
        }

        @Test
        void leagueMemberAdded_withoutActor_isNull() {
            var dto = (LeagueMemberAddedNotificationGraphQLDto)
                    convert(NotificationTemplate.LEAGUE_MEMBER_ADDED, Map.of("leagueId", 10));
            assertThat(dto.getActorId()).isNull();
        }

        @Test
        void groupMemberAdded() {
            var dto = (GroupMemberAddedNotificationGraphQLDto)
                    convert(NotificationTemplate.GROUP_MEMBER_ADDED, Map.of("groupId", 11, "actorId", 1));
            assertThat(dto.getGroupId()).isEqualTo(11L);
            assertThat(dto.getActorId()).isEqualTo(1L);
        }

        @Test
        void leagueMemberRemoved() {
            var dto = (LeagueMemberRemovedNotificationGraphQLDto)
                    convert(NotificationTemplate.LEAGUE_MEMBER_REMOVED, Map.of("leagueId", 10, "actorId", 1));
            assertThat(dto.getLeagueId()).isEqualTo(10L);
            assertThat(dto.getActorId()).isEqualTo(1L);
        }

        @Test
        void groupMemberRemoved_withoutActor_isNull() {
            var dto = (GroupMemberRemovedNotificationGraphQLDto)
                    convert(NotificationTemplate.GROUP_MEMBER_REMOVED, Map.of("groupId", 11));
            assertThat(dto.getGroupId()).isEqualTo(11L);
            assertThat(dto.getActorId()).isNull();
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
        void gameForfeited() {
            var dto = (GameForfeitedNotificationGraphQLDto)
                    convert(NotificationTemplate.GAME_FORFEITED, Map.of("gameId", 200));
            assertThat(dto.getGameId()).isEqualTo(200L);
        }
    }

    @Nested
    class ScheduledReminders {

        @Test
        void gameSeriesOccurrenceUpcoming_beforeMaterialization_hasNoGame() {
            var dto = (GameSeriesOccurrenceUpcomingNotificationGraphQLDto) convert(
                    NotificationTemplate.GAME_SERIES_OCCURRENCE_UPCOMING,
                    Map.of("seriesId", 8, "occurrenceDate", "2026-06-02"));
            assertThat(dto.getSeriesId()).isEqualTo(8L);
            assertThat(dto.getOccurrenceDate()).isEqualTo(LocalDate.of(2026, 6, 2));
            assertThat(dto.getGameId()).isNull();
        }

        @Test
        void gameSeriesOccurrenceReminder_afterMaterialization_carriesGame() {
            var dto = (GameSeriesOccurrenceReminderNotificationGraphQLDto) convert(
                    NotificationTemplate.GAME_SERIES_OCCURRENCE_REMINDER,
                    Map.of("seriesId", 8, "occurrenceDate", "2026-06-02", "gameId", 200));
            assertThat(dto.getSeriesId()).isEqualTo(8L);
            assertThat(dto.getOccurrenceDate()).isEqualTo(LocalDate.of(2026, 6, 2));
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
    class RsvpAndResults {

        @Test
        void rsvpWaitlistPromoted_beforeMaterialization_hasNoGame() {
            var dto = (RsvpWaitlistPromotedNotificationGraphQLDto) convert(
                    NotificationTemplate.RSVP_WAITLIST_PROMOTED, Map.of("seriesId", 8, "occurrenceDate", "2026-06-02"));
            assertThat(dto.getSeriesId()).isEqualTo(8L);
            assertThat(dto.getOccurrenceDate()).isEqualTo(LocalDate.of(2026, 6, 2));
            assertThat(dto.getGameId()).isNull();
        }

        @Test
        void rsvpWaitlistPromoted_afterMaterialization_hasGame() {
            var dto = (RsvpWaitlistPromotedNotificationGraphQLDto) convert(
                    NotificationTemplate.RSVP_WAITLIST_PROMOTED,
                    Map.of("seriesId", 8, "occurrenceDate", "2026-06-02", "gameId", 200));
            assertThat(dto.getGameId()).isEqualTo(200L);
        }

        @Test
        void gameIssueReported_withNote() {
            var dto = (GameIssueReportedNotificationGraphQLDto) convert(
                    NotificationTemplate.GAME_ISSUE_REPORTED,
                    Map.of("gameId", 200, "reporterId", 42, "concernType", "INCORRECT_SCORE", "note", "21-19"));
            assertThat(dto.getGameId()).isEqualTo(200L);
            assertThat(dto.getReporterId()).isEqualTo(42L);
            assertThat(dto.getConcernType()).isEqualTo("INCORRECT_SCORE");
            assertThat(dto.getNote()).isEqualTo("21-19");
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
        void gameResultVoided() {
            var dto = (GameResultVoidedNotificationGraphQLDto) convert(
                    NotificationTemplate.GAME_RESULT_VOIDED,
                    Map.of("gameId", 200, "voidedById", 43, "reason", "bad data"));
            assertThat(dto.getGameId()).isEqualTo(200L);
            assertThat(dto.getVoidedById()).isEqualTo(43L);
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
