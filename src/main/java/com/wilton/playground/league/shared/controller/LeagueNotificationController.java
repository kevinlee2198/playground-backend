package com.wilton.playground.league.shared.controller;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.league.casual.controller.dto.GameSeriesGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GameSeriesOccurrenceGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.service.GameSeriesService;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.casual.service.dto.GameSeriesOccurrence;
import com.wilton.playground.league.casual.service.dto.SeriesDate;
import com.wilton.playground.league.competition.controller.BatchUserResolver;
import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.SeasonGraphQLDto;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.shared.controller.dto.InvitationGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.InviteLinkGraphQLDto;
import com.wilton.playground.league.shared.domain.Invitation;
import com.wilton.playground.league.shared.domain.InviteLink;
import com.wilton.playground.league.shared.repository.InvitationRepository;
import com.wilton.playground.league.shared.repository.InviteLinkRepository;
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
import com.wilton.playground.notification.controller.dto.RsvpWaitlistPromotedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.SeasonStatusChangedNotificationGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.web.bind.annotation.RestController;

/**
 * Field resolvers for the league / group notification types (PR 11, PR 12). The notifications themselves
 * are served by the notification module's {@code notifications} connection — only to their
 * recipient — and their DTOs carry ids only. Resolution models, deliberately:
 *
 * <ul>
 *   <li>{@code game} links are Cerbos-filtered through {@code GameService.getGames}, exactly like
 *       {@code GameStartedNotification.game}. A game the viewer can no longer read resolves to null.
 *   <li>{@code league}, {@code group} and {@code season} links are live nodes that open the whole
 *       aggregate (members, rosters, standings), so they are Cerbos-filtered too: a removed member
 *       gets null. {@code leagueName} / {@code groupName} stay unfiltered, so the notification still
 *       says which league or group it is about.
 *   <li>{@code invitation} / {@code inviteLink} are read unfiltered: they reach the owner only through their
 *       read-gated {@code owner} field ({@code InvitationFieldController}).
 *   <li>{@code series} and the live {@code occurrence} link of #12 / #13 are member-only: a series
 *       exposes its member-only group and occurrences (whose resolvers reject non-members), and an
 *       occurrence carries every member's RSVP. Former members and non-member roster players get
 *       null and reach the game through the Cerbos-filtered {@code game} link instead.
 * </ul>
 */
@RestController
public class LeagueNotificationController {

    private final PlaygroundUserService playgroundUserService;
    private final GameService gameService;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;
    private final LeagueService leagueService;
    private final GroupService groupService;
    private final SeasonRepository seasonRepository;
    private final GameSeriesService gameSeriesService;
    private final InvitationRepository invitationRepository;
    private final InviteLinkRepository inviteLinkRepository;
    private final ConversionService conversionService;

    @Autowired
    public LeagueNotificationController(
            PlaygroundUserService playgroundUserService,
            GameService gameService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            LeagueService leagueService,
            GroupService groupService,
            SeasonRepository seasonRepository,
            GameSeriesService gameSeriesService,
            InvitationRepository invitationRepository,
            InviteLinkRepository inviteLinkRepository,
            ConversionService conversionService) {
        this.playgroundUserService = playgroundUserService;
        this.gameService = gameService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
        this.leagueService = leagueService;
        this.groupService = groupService;
        this.seasonRepository = seasonRepository;
        this.gameSeriesService = gameSeriesService;
        this.invitationRepository = invitationRepository;
        this.inviteLinkRepository = inviteLinkRepository;
        this.conversionService = conversionService;
    }

    // --- #1-#4 invitations ---------------------------------------------------------------------

    @BatchMapping(typeName = "InvitationReceivedNotification", field = "invitation")
    public Map<InvitationReceivedNotificationGraphQLDto, InvitationGraphQLDto> invitationReceivedInvitation(
            List<InvitationReceivedNotificationGraphQLDto> notifications) {
        return invitations(notifications, InvitationReceivedNotificationGraphQLDto::getInvitationId);
    }

    @BatchMapping(typeName = "InvitationReceivedNotification", field = "inviter")
    public Map<InvitationReceivedNotificationGraphQLDto, UserGraphQLDto> invitationReceivedInviter(
            List<InvitationReceivedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return users(notifications, InvitationReceivedNotificationGraphQLDto::getInviterId, principal);
    }

    @BatchMapping(typeName = "InvitationAcceptedNotification", field = "invitation")
    public Map<InvitationAcceptedNotificationGraphQLDto, InvitationGraphQLDto> invitationAcceptedInvitation(
            List<InvitationAcceptedNotificationGraphQLDto> notifications) {
        return invitations(notifications, InvitationAcceptedNotificationGraphQLDto::getInvitationId);
    }

    @BatchMapping(typeName = "InvitationAcceptedNotification", field = "acceptedBy")
    public Map<InvitationAcceptedNotificationGraphQLDto, UserGraphQLDto> invitationAcceptedBy(
            List<InvitationAcceptedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return users(notifications, InvitationAcceptedNotificationGraphQLDto::getAccepterId, principal);
    }

    @BatchMapping(typeName = "InvitationDeclinedNotification", field = "invitation")
    public Map<InvitationDeclinedNotificationGraphQLDto, InvitationGraphQLDto> invitationDeclinedInvitation(
            List<InvitationDeclinedNotificationGraphQLDto> notifications) {
        return invitations(notifications, InvitationDeclinedNotificationGraphQLDto::getInvitationId);
    }

    @BatchMapping(typeName = "InvitationDeclinedNotification", field = "declinedBy")
    public Map<InvitationDeclinedNotificationGraphQLDto, UserGraphQLDto> invitationDeclinedBy(
            List<InvitationDeclinedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return users(notifications, InvitationDeclinedNotificationGraphQLDto::getDeclinerId, principal);
    }

    @BatchMapping(typeName = "InviteLinkRedeemedNotification", field = "inviteLink")
    public Map<InviteLinkRedeemedNotificationGraphQLDto, InviteLinkGraphQLDto> inviteLinkRedeemedLink(
            List<InviteLinkRedeemedNotificationGraphQLDto> notifications) {
        return aggregates(
                notifications,
                InviteLinkRedeemedNotificationGraphQLDto::getInviteLinkId,
                inviteLinkRepository::findAllById,
                InviteLink::getId,
                InviteLinkGraphQLDto.class);
    }

    @BatchMapping(typeName = "InviteLinkRedeemedNotification", field = "redeemedBy")
    public Map<InviteLinkRedeemedNotificationGraphQLDto, UserGraphQLDto> inviteLinkRedeemedBy(
            List<InviteLinkRedeemedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return users(notifications, InviteLinkRedeemedNotificationGraphQLDto::getRedeemerId, principal);
    }

    // --- #5 / #6 memberships -------------------------------------------------------------------

    @BatchMapping(typeName = "LeagueMemberAddedNotification", field = "league")
    public Map<LeagueMemberAddedNotificationGraphQLDto, LeagueGraphQLDto> leagueMemberAddedLeague(
            List<LeagueMemberAddedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return leagues(notifications, LeagueMemberAddedNotificationGraphQLDto::getLeagueId, principal);
    }

    @BatchMapping(typeName = "LeagueMemberAddedNotification", field = "leagueName")
    public Map<LeagueMemberAddedNotificationGraphQLDto, String> leagueMemberAddedLeagueName(
            List<LeagueMemberAddedNotificationGraphQLDto> notifications) {
        return leagueNames(notifications, LeagueMemberAddedNotificationGraphQLDto::getLeagueId);
    }

    @BatchMapping(typeName = "LeagueMemberAddedNotification", field = "addedBy")
    public Map<LeagueMemberAddedNotificationGraphQLDto, UserGraphQLDto> leagueMemberAddedBy(
            List<LeagueMemberAddedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return users(notifications, LeagueMemberAddedNotificationGraphQLDto::getActorId, principal);
    }

    @BatchMapping(typeName = "GroupMemberAddedNotification", field = "group")
    public Map<GroupMemberAddedNotificationGraphQLDto, GroupGraphQLDto> groupMemberAddedGroup(
            List<GroupMemberAddedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return groups(notifications, GroupMemberAddedNotificationGraphQLDto::getGroupId, principal);
    }

    @BatchMapping(typeName = "GroupMemberAddedNotification", field = "groupName")
    public Map<GroupMemberAddedNotificationGraphQLDto, String> groupMemberAddedGroupName(
            List<GroupMemberAddedNotificationGraphQLDto> notifications) {
        return groupNames(notifications, GroupMemberAddedNotificationGraphQLDto::getGroupId);
    }

    @BatchMapping(typeName = "GroupMemberAddedNotification", field = "addedBy")
    public Map<GroupMemberAddedNotificationGraphQLDto, UserGraphQLDto> groupMemberAddedBy(
            List<GroupMemberAddedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return users(notifications, GroupMemberAddedNotificationGraphQLDto::getActorId, principal);
    }

    @BatchMapping(typeName = "LeagueMemberRemovedNotification", field = "league")
    public Map<LeagueMemberRemovedNotificationGraphQLDto, LeagueGraphQLDto> leagueMemberRemovedLeague(
            List<LeagueMemberRemovedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return leagues(notifications, LeagueMemberRemovedNotificationGraphQLDto::getLeagueId, principal);
    }

    @BatchMapping(typeName = "LeagueMemberRemovedNotification", field = "leagueName")
    public Map<LeagueMemberRemovedNotificationGraphQLDto, String> leagueMemberRemovedLeagueName(
            List<LeagueMemberRemovedNotificationGraphQLDto> notifications) {
        return leagueNames(notifications, LeagueMemberRemovedNotificationGraphQLDto::getLeagueId);
    }

    @BatchMapping(typeName = "LeagueMemberRemovedNotification", field = "removedBy")
    public Map<LeagueMemberRemovedNotificationGraphQLDto, UserGraphQLDto> leagueMemberRemovedBy(
            List<LeagueMemberRemovedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return users(notifications, LeagueMemberRemovedNotificationGraphQLDto::getActorId, principal);
    }

    @BatchMapping(typeName = "GroupMemberRemovedNotification", field = "group")
    public Map<GroupMemberRemovedNotificationGraphQLDto, GroupGraphQLDto> groupMemberRemovedGroup(
            List<GroupMemberRemovedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return groups(notifications, GroupMemberRemovedNotificationGraphQLDto::getGroupId, principal);
    }

    @BatchMapping(typeName = "GroupMemberRemovedNotification", field = "groupName")
    public Map<GroupMemberRemovedNotificationGraphQLDto, String> groupMemberRemovedGroupName(
            List<GroupMemberRemovedNotificationGraphQLDto> notifications) {
        return groupNames(notifications, GroupMemberRemovedNotificationGraphQLDto::getGroupId);
    }

    @BatchMapping(typeName = "GroupMemberRemovedNotification", field = "removedBy")
    public Map<GroupMemberRemovedNotificationGraphQLDto, UserGraphQLDto> groupMemberRemovedBy(
            List<GroupMemberRemovedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return users(notifications, GroupMemberRemovedNotificationGraphQLDto::getActorId, principal);
    }

    @BatchMapping(typeName = "LeagueArchivedNotification", field = "league")
    public Map<LeagueArchivedNotificationGraphQLDto, LeagueGraphQLDto> leagueArchivedLeague(
            List<LeagueArchivedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return leagues(notifications, LeagueArchivedNotificationGraphQLDto::getLeagueId, principal);
    }

    @BatchMapping(typeName = "LeagueArchivedNotification", field = "leagueName")
    public Map<LeagueArchivedNotificationGraphQLDto, String> leagueArchivedLeagueName(
            List<LeagueArchivedNotificationGraphQLDto> notifications) {
        return leagueNames(notifications, LeagueArchivedNotificationGraphQLDto::getLeagueId);
    }

    @BatchMapping(typeName = "LeagueArchivedNotification", field = "archivedBy")
    public Map<LeagueArchivedNotificationGraphQLDto, UserGraphQLDto> leagueArchivedBy(
            List<LeagueArchivedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return users(notifications, LeagueArchivedNotificationGraphQLDto::getActorId, principal);
    }

    // --- #7 season ---------------------------------------------------------------------------

    @BatchMapping(typeName = "SeasonStatusChangedNotification", field = "season")
    public Map<SeasonStatusChangedNotificationGraphQLDto, SeasonGraphQLDto> seasonStatusChangedSeason(
            List<SeasonStatusChangedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return aggregates(
                notifications,
                SeasonStatusChangedNotificationGraphQLDto::getSeasonId,
                ids -> readableSeasons(ids, principal),
                Season::getId,
                SeasonGraphQLDto.class);
    }

    // --- #8-#11 schedule -----------------------------------------------------------------------

    @BatchMapping(typeName = "GameScheduledNotification", field = "game")
    public Map<GameScheduledNotificationGraphQLDto, GameGraphQLDto> gameScheduledGame(
            List<GameScheduledNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return games(notifications, GameScheduledNotificationGraphQLDto::getGameId, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "GameRescheduledNotification", field = "game")
    public Map<GameRescheduledNotificationGraphQLDto, GameGraphQLDto> gameRescheduledGame(
            List<GameRescheduledNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return games(notifications, GameRescheduledNotificationGraphQLDto::getGameId, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "GameCancelledNotification", field = "game")
    public Map<GameCancelledNotificationGraphQLDto, GameGraphQLDto> gameCancelledGame(
            List<GameCancelledNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return games(notifications, GameCancelledNotificationGraphQLDto::getGameId, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "GameForfeitedNotification", field = "game")
    public Map<GameForfeitedNotificationGraphQLDto, GameGraphQLDto> gameForfeitedGame(
            List<GameForfeitedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return games(notifications, GameForfeitedNotificationGraphQLDto::getGameId, principal, blockedUserContext);
    }

    // --- #12 / #13 scheduled reminders --------------------------------------------------------

    @BatchMapping(typeName = "GameSeriesOccurrenceUpcomingNotification", field = "series")
    public Map<GameSeriesOccurrenceUpcomingNotificationGraphQLDto, GameSeriesGraphQLDto> occurrenceUpcomingSeries(
            List<GameSeriesOccurrenceUpcomingNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return series(notifications, GameSeriesOccurrenceUpcomingNotificationGraphQLDto::getSeriesId, principal);
    }

    @BatchMapping(typeName = "GameSeriesOccurrenceUpcomingNotification", field = "game")
    public Map<GameSeriesOccurrenceUpcomingNotificationGraphQLDto, GameGraphQLDto> occurrenceUpcomingGame(
            List<GameSeriesOccurrenceUpcomingNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return games(
                notifications,
                GameSeriesOccurrenceUpcomingNotificationGraphQLDto::getGameId,
                principal,
                blockedUserContext);
    }

    @BatchMapping(typeName = "GameSeriesOccurrenceUpcomingNotification", field = "occurrence")
    public Map<GameSeriesOccurrenceUpcomingNotificationGraphQLDto, GameSeriesOccurrenceGraphQLDto>
            occurrenceUpcomingOccurrence(
                    List<GameSeriesOccurrenceUpcomingNotificationGraphQLDto> notifications,
                    @ContextValue(required = false) PlaygroundPrincipal principal) {
        return occurrences(
                notifications,
                GameSeriesOccurrenceUpcomingNotificationGraphQLDto::getSeriesId,
                GameSeriesOccurrenceUpcomingNotificationGraphQLDto::getOccurrenceDate,
                principal);
    }

    @BatchMapping(typeName = "GameSeriesOccurrenceReminderNotification", field = "series")
    public Map<GameSeriesOccurrenceReminderNotificationGraphQLDto, GameSeriesGraphQLDto> occurrenceReminderSeries(
            List<GameSeriesOccurrenceReminderNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return series(notifications, GameSeriesOccurrenceReminderNotificationGraphQLDto::getSeriesId, principal);
    }

    @BatchMapping(typeName = "GameSeriesOccurrenceReminderNotification", field = "game")
    public Map<GameSeriesOccurrenceReminderNotificationGraphQLDto, GameGraphQLDto> occurrenceReminderGame(
            List<GameSeriesOccurrenceReminderNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return games(
                notifications,
                GameSeriesOccurrenceReminderNotificationGraphQLDto::getGameId,
                principal,
                blockedUserContext);
    }

    @BatchMapping(typeName = "GameSeriesOccurrenceReminderNotification", field = "occurrence")
    public Map<GameSeriesOccurrenceReminderNotificationGraphQLDto, GameSeriesOccurrenceGraphQLDto>
            occurrenceReminderOccurrence(
                    List<GameSeriesOccurrenceReminderNotificationGraphQLDto> notifications,
                    @ContextValue(required = false) PlaygroundPrincipal principal) {
        return occurrences(
                notifications,
                GameSeriesOccurrenceReminderNotificationGraphQLDto::getSeriesId,
                GameSeriesOccurrenceReminderNotificationGraphQLDto::getOccurrenceDate,
                principal);
    }

    @BatchMapping(typeName = "GameReminderNotification", field = "game")
    public Map<GameReminderNotificationGraphQLDto, GameGraphQLDto> gameReminderGame(
            List<GameReminderNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return games(notifications, GameReminderNotificationGraphQLDto::getGameId, principal, blockedUserContext);
    }

    // --- #14 waitlist --------------------------------------------------------------------------

    @BatchMapping(typeName = "RsvpWaitlistPromotedNotification", field = "series")
    public Map<RsvpWaitlistPromotedNotificationGraphQLDto, GameSeriesGraphQLDto> waitlistPromotedSeries(
            List<RsvpWaitlistPromotedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return series(notifications, RsvpWaitlistPromotedNotificationGraphQLDto::getSeriesId, principal);
    }

    @BatchMapping(typeName = "RsvpWaitlistPromotedNotification", field = "game")
    public Map<RsvpWaitlistPromotedNotificationGraphQLDto, GameGraphQLDto> waitlistPromotedGame(
            List<RsvpWaitlistPromotedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return games(
                notifications, RsvpWaitlistPromotedNotificationGraphQLDto::getGameId, principal, blockedUserContext);
    }

    // --- #15-#17 issues and results ------------------------------------------------------------

    @BatchMapping(typeName = "GameIssueReportedNotification", field = "game")
    public Map<GameIssueReportedNotificationGraphQLDto, GameGraphQLDto> gameIssueReportedGame(
            List<GameIssueReportedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return games(notifications, GameIssueReportedNotificationGraphQLDto::getGameId, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "GameIssueReportedNotification", field = "reporter")
    public Map<GameIssueReportedNotificationGraphQLDto, UserGraphQLDto> gameIssueReporter(
            List<GameIssueReportedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return users(notifications, GameIssueReportedNotificationGraphQLDto::getReporterId, principal);
    }

    @BatchMapping(typeName = "GameResultReportedNotification", field = "game")
    public Map<GameResultReportedNotificationGraphQLDto, GameGraphQLDto> gameResultReportedGame(
            List<GameResultReportedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return games(notifications, GameResultReportedNotificationGraphQLDto::getGameId, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "GameResultReportedNotification", field = "reporter")
    public Map<GameResultReportedNotificationGraphQLDto, UserGraphQLDto> gameResultReporter(
            List<GameResultReportedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return users(notifications, GameResultReportedNotificationGraphQLDto::getReporterId, principal);
    }

    @BatchMapping(typeName = "GameResultConfirmedNotification", field = "game")
    public Map<GameResultConfirmedNotificationGraphQLDto, GameGraphQLDto> gameResultConfirmedGame(
            List<GameResultConfirmedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return games(
                notifications, GameResultConfirmedNotificationGraphQLDto::getGameId, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "GameResultConfirmedNotification", field = "confirmedBy")
    public Map<GameResultConfirmedNotificationGraphQLDto, UserGraphQLDto> gameResultConfirmedBy(
            List<GameResultConfirmedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return users(notifications, GameResultConfirmedNotificationGraphQLDto::getConfirmerId, principal);
    }

    @BatchMapping(typeName = "GameResultDisputedNotification", field = "game")
    public Map<GameResultDisputedNotificationGraphQLDto, GameGraphQLDto> gameResultDisputedGame(
            List<GameResultDisputedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return games(notifications, GameResultDisputedNotificationGraphQLDto::getGameId, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "GameResultDisputedNotification", field = "disputedBy")
    public Map<GameResultDisputedNotificationGraphQLDto, UserGraphQLDto> gameResultDisputedBy(
            List<GameResultDisputedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return users(notifications, GameResultDisputedNotificationGraphQLDto::getDisputedById, principal);
    }

    /**
     * The dispute is delivered across a block, but its note is withheld: {@link BlockedUserContext} is
     * bidirectional, so this covers a block in either direction between the viewer and the disputer.
     */
    @BatchMapping(typeName = "GameResultDisputedNotification", field = "note")
    public Map<GameResultDisputedNotificationGraphQLDto, String> gameResultDisputedNote(
            List<GameResultDisputedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        BlockedUserContext blocked = BlockedUserContext.orEmpty(blockedUserContext);
        Map<GameResultDisputedNotificationGraphQLDto, String> result = new HashMap<>();
        for (GameResultDisputedNotificationGraphQLDto notification : notifications) {
            boolean withheld =
                    notification.getDisputedById() != null && blocked.isBlocked(notification.getDisputedById());
            result.put(notification, withheld ? null : notification.getNote());
        }
        return result;
    }

    @BatchMapping(typeName = "GameResultVoidedNotification", field = "game")
    public Map<GameResultVoidedNotificationGraphQLDto, GameGraphQLDto> gameResultVoidedGame(
            List<GameResultVoidedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return games(notifications, GameResultVoidedNotificationGraphQLDto::getGameId, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "GameResultVoidedNotification", field = "voidedBy")
    public Map<GameResultVoidedNotificationGraphQLDto, UserGraphQLDto> gameResultVoidedBy(
            List<GameResultVoidedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return users(notifications, GameResultVoidedNotificationGraphQLDto::getVoidedById, principal);
    }

    // --- helpers -------------------------------------------------------------------------------

    private <T> Map<T, UserGraphQLDto> users(
            List<T> notifications, Function<T, Long> userId, PlaygroundPrincipal principal) {
        return BatchUserResolver.resolveBatch(
                notifications, userId, principal, playgroundUserService, conversionService);
    }

    /** Cerbos-filtered: games the viewer cannot read are absent from the result and map to null. */
    private <T> Map<T, GameGraphQLDto> games(
            List<T> notifications,
            Function<T, Long> gameId,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        Set<Long> ids = collectIds(notifications, gameId);
        Map<Long, GameGraphQLDto> byId = new HashMap<>();
        if (!ids.isEmpty()) {
            byId.putAll(gameGraphQLDtoFactory.createMap(gameService
                    .getGames(ids, Scrollable.ofSize(ids.size()), principal, blockedUserContext)
                    .getContent()));
        }
        return bySource(notifications, gameId, byId);
    }

    private <T> Map<T, LeagueGraphQLDto> leagues(
            List<T> notifications, Function<T, Long> leagueId, PlaygroundPrincipal principal) {
        return aggregates(
                notifications,
                leagueId,
                ids -> leagueService.findReadableByIds(ids, effective(principal)),
                League::getId,
                LeagueGraphQLDto.class);
    }

    private <T> Map<T, GroupGraphQLDto> groups(
            List<T> notifications, Function<T, Long> groupId, PlaygroundPrincipal principal) {
        return aggregates(
                notifications,
                groupId,
                ids -> groupService.findReadableByIds(ids, effective(principal)).values(),
                Group::getId,
                GroupGraphQLDto.class);
    }

    /** A season resolves only while the viewer may read its league, like {@code Game.season}. */
    private List<Season> readableSeasons(Set<Long> seasonIds, PlaygroundPrincipal principal) {
        List<Season> seasons = seasonRepository.findAllById(seasonIds);
        Set<Long> leagueIds = collectIds(seasons, Season::getLeagueId);
        Set<Long> readableLeagueIds = new HashSet<>();
        for (League league : leagueService.findReadableByIds(leagueIds, effective(principal))) {
            readableLeagueIds.add(league.getId());
        }
        return seasons.stream()
                .filter(season -> readableLeagueIds.contains(season.getLeagueId()))
                .toList();
    }

    /** Unfiltered, name only: a removed member still sees which league the notification is about. */
    private <T> Map<T, String> leagueNames(List<T> notifications, Function<T, Long> leagueId) {
        return aggregates(notifications, leagueId, leagueService::findAllByIds, League::getId, League::getName);
    }

    /** Unfiltered, name only, like {@link #leagueNames}. */
    private <T> Map<T, String> groupNames(List<T> notifications, Function<T, Long> groupId) {
        return aggregates(notifications, groupId, groupService::findAllByIds, Group::getId, Group::getName);
    }

    /** Member-only: series the viewer cannot read map to null (see the class comment). */
    private <T> Map<T, GameSeriesGraphQLDto> series(
            List<T> notifications, Function<T, Long> seriesId, PlaygroundPrincipal principal) {
        return aggregates(
                notifications,
                seriesId,
                ids -> gameSeriesService
                        .findReadableByIds(ids, effective(principal))
                        .values(),
                GameSeries::getId,
                GameSeriesGraphQLDto.class);
    }

    /**
     * Member-only, like {@code series}: the occurrence exposes every member's RSVP, so it resolves
     * only while the viewer may read the series ({@code GameSeriesService.findOccurrences}).
     * The materialized game is built the way {@code GameSeries.upcomingOccurrences} builds it.
     */
    private <T> Map<T, GameSeriesOccurrenceGraphQLDto> occurrences(
            List<T> notifications,
            Function<T, Long> seriesId,
            Function<T, LocalDate> occurrenceDate,
            PlaygroundPrincipal principal) {
        Set<SeriesDate> keys = new HashSet<>();
        for (T notification : notifications) {
            keys.add(new SeriesDate(seriesId.apply(notification), occurrenceDate.apply(notification)));
        }
        keys.removeIf(key -> key.seriesId() == null || key.date() == null);
        Map<SeriesDate, GameSeriesOccurrence> found = gameSeriesService.findOccurrences(keys, effective(principal));
        Map<Long, GameGraphQLDto> gamesById = gameGraphQLDtoFactory.createMap(found.values().stream()
                .map(GameSeriesOccurrence::materializedGame)
                .filter(Objects::nonNull)
                .toList());
        Map<T, GameSeriesOccurrenceGraphQLDto> result = new HashMap<>();
        for (T notification : notifications) {
            GameSeriesOccurrence occurrence =
                    found.get(new SeriesDate(seriesId.apply(notification), occurrenceDate.apply(notification)));
            result.put(notification, occurrence == null ? null : toOccurrenceDto(occurrence, gamesById));
        }
        return result;
    }

    private GameSeriesOccurrenceGraphQLDto toOccurrenceDto(
            GameSeriesOccurrence occurrence, Map<Long, GameGraphQLDto> gamesById) {
        Game game = occurrence.materializedGame();
        return new GameSeriesOccurrenceGraphQLDto(
                conversionService.convert(occurrence.series(), GameSeriesGraphQLDto.class),
                occurrence.localOccurrenceDate(),
                occurrence.startInstant(),
                occurrence.skipped(),
                game == null ? null : gamesById.get(game.getId()));
    }

    private <T> Map<T, InvitationGraphQLDto> invitations(List<T> notifications, Function<T, Long> invitationId) {
        return aggregates(
                notifications,
                invitationId,
                invitationRepository::findAllById,
                Invitation::getId,
                InvitationGraphQLDto.class);
    }

    /** Batch read of a league aggregate through {@code loader}; ids it doesn't return map to null. */
    private <T, E, D> Map<T, D> aggregates(
            List<T> notifications,
            Function<T, Long> sourceId,
            Function<Set<Long>, ? extends Iterable<E>> loader,
            Function<E, Long> entityId,
            Class<D> dtoType) {
        return aggregates(
                notifications, sourceId, loader, entityId, entity -> conversionService.convert(entity, dtoType));
    }

    private static <T, E, V> Map<T, V> aggregates(
            List<T> notifications,
            Function<T, Long> sourceId,
            Function<Set<Long>, ? extends Iterable<E>> loader,
            Function<E, Long> entityId,
            Function<E, V> value) {
        Set<Long> ids = collectIds(notifications, sourceId);
        Map<Long, V> byId = new HashMap<>();
        if (!ids.isEmpty()) {
            for (E entity : loader.apply(ids)) {
                byId.put(entityId.apply(entity), value.apply(entity));
            }
        }
        return bySource(notifications, sourceId, byId);
    }

    private static PlaygroundPrincipal effective(PlaygroundPrincipal principal) {
        return principal != null ? principal : SecurityUtil.getAnonymousUser();
    }

    private static <T> Set<Long> collectIds(List<T> notifications, Function<T, Long> id) {
        Set<Long> ids = new HashSet<>();
        for (T notification : notifications) {
            Long value = id.apply(notification);
            if (value != null) {
                ids.add(value);
            }
        }
        return ids;
    }

    /** HashMap, not Collectors.toMap: values are null for missing / filtered targets. */
    private static <T, D> Map<T, D> bySource(List<T> notifications, Function<T, Long> id, Map<Long, D> byId) {
        Map<T, D> result = new HashMap<>();
        for (T notification : notifications) {
            Long value = id.apply(notification);
            result.put(notification, value == null ? null : byId.get(value));
        }
        return result;
    }
}
