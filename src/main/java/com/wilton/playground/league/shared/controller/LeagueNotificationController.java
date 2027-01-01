package com.wilton.playground.league.shared.controller;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.league.casual.controller.dto.GameSeriesGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.service.GameSeriesService;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueTeamGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.OrganizationGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.SeasonGraphQLDto;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.Organization;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.LeagueTeamService;
import com.wilton.playground.league.competition.service.OrganizationService;
import com.wilton.playground.league.shared.controller.dto.CommunityGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.CommunityPreviewGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.InvitationGraphQLDto;
import com.wilton.playground.league.shared.domain.Community;
import com.wilton.playground.league.shared.domain.Invitation;
import com.wilton.playground.league.shared.domain.InvitationStatus;
import com.wilton.playground.league.shared.repository.InvitationRepository;
import com.wilton.playground.league.shared.service.Communities;
import com.wilton.playground.notification.controller.dto.GameForfeitedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameIssueReportedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameResultConfirmedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameResultDisputedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameResultReopenedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameResultReportedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameScheduledNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GamesChangedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.InvitationReceivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.LeagueArchivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.MemberJoinedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.MemberRemovedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.NameTakenNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.SeasonStatusChangedNotificationGraphQLDto;
import com.wilton.playground.user.controller.dto.PersonGraphQLDto;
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

@RestController
class LeagueNotificationController {

    private final GameService gameService;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;
    private final LeagueService leagueService;
    private final LeagueTeamService leagueTeamService;
    private final GroupService groupService;
    private final GameSeriesService gameSeriesService;
    private final OrganizationService organizationService;
    private final SeasonRepository seasonRepository;
    private final InvitationRepository invitationRepository;
    private final Communities communities;
    private final PersonResolver personResolver;
    private final ConversionService conversionService;

    @Autowired
    LeagueNotificationController(
            GameService gameService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            LeagueService leagueService,
            LeagueTeamService leagueTeamService,
            GroupService groupService,
            GameSeriesService gameSeriesService,
            OrganizationService organizationService,
            SeasonRepository seasonRepository,
            InvitationRepository invitationRepository,
            Communities communities,
            PersonResolver personResolver,
            ConversionService conversionService) {
        this.gameService = gameService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
        this.leagueService = leagueService;
        this.leagueTeamService = leagueTeamService;
        this.groupService = groupService;
        this.gameSeriesService = gameSeriesService;
        this.organizationService = organizationService;
        this.seasonRepository = seasonRepository;
        this.invitationRepository = invitationRepository;
        this.communities = communities;
        this.personResolver = personResolver;
        this.conversionService = conversionService;
    }

    @BatchMapping(typeName = "InvitationReceivedNotification", field = "invitation")
    public Map<InvitationReceivedNotificationGraphQLDto, InvitationGraphQLDto> invitationReceivedInvitation(
            List<InvitationReceivedNotificationGraphQLDto> notifications) {
        return aggregates(
                notifications,
                InvitationReceivedNotificationGraphQLDto::getInvitationId,
                ids -> invitationRepository.findByIdInAndStatus(ids, InvitationStatus.SENT),
                Invitation::getId,
                InvitationGraphQLDto::of);
    }

    @BatchMapping(typeName = "InvitationReceivedNotification", field = "inviter")
    public Map<InvitationReceivedNotificationGraphQLDto, PersonGraphQLDto> invitationReceivedInviter(
            List<InvitationReceivedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return personResolver.accounts(
                notifications, InvitationReceivedNotificationGraphQLDto::getInviterId, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "InvitationReceivedNotification", field = "community")
    public Map<InvitationReceivedNotificationGraphQLDto, CommunityPreviewGraphQLDto> invitationReceivedCommunity(
            List<InvitationReceivedNotificationGraphQLDto> notifications) {
        return communityPreviews(notifications, InvitationReceivedNotificationGraphQLDto::getCommunityId);
    }

    @BatchMapping(typeName = "MemberJoinedNotification", field = "community")
    public Map<MemberJoinedNotificationGraphQLDto, CommunityPreviewGraphQLDto> memberJoinedCommunity(
            List<MemberJoinedNotificationGraphQLDto> notifications) {
        return communityPreviews(notifications, MemberJoinedNotificationGraphQLDto::getCommunityId);
    }

    @BatchMapping(typeName = "MemberJoinedNotification", field = "person")
    public Map<MemberJoinedNotificationGraphQLDto, PersonGraphQLDto> memberJoinedPerson(
            List<MemberJoinedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return personResolver.accounts(
                notifications, MemberJoinedNotificationGraphQLDto::getUserId, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "NameTakenNotification", field = "community")
    public Map<NameTakenNotificationGraphQLDto, CommunityPreviewGraphQLDto> nameTakenCommunity(
            List<NameTakenNotificationGraphQLDto> notifications) {
        return communityPreviews(notifications, NameTakenNotificationGraphQLDto::getCommunityId);
    }

    @BatchMapping(typeName = "NameTakenNotification", field = "by")
    public Map<NameTakenNotificationGraphQLDto, PersonGraphQLDto> nameTakenBy(
            List<NameTakenNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return personResolver.accounts(
                notifications, NameTakenNotificationGraphQLDto::getActorId, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "GamesChangedNotification", field = "group")
    public Map<GamesChangedNotificationGraphQLDto, GroupGraphQLDto> gamesChangedGroup(
            List<GamesChangedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return groups(notifications, GamesChangedNotificationGraphQLDto::getGroupId, principal);
    }

    @BatchMapping(typeName = "GamesChangedNotification", field = "season")
    public Map<GamesChangedNotificationGraphQLDto, SeasonGraphQLDto> gamesChangedSeason(
            List<GamesChangedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return seasons(notifications, GamesChangedNotificationGraphQLDto::getSeasonId, principal);
    }

    @BatchMapping(typeName = "GamesChangedNotification", field = "by")
    public Map<GamesChangedNotificationGraphQLDto, PersonGraphQLDto> gamesChangedBy(
            List<GamesChangedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return accountsIfAny(
                notifications, GamesChangedNotificationGraphQLDto::getActorId, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "GamesChangedNotification", field = "newSeries")
    public Map<GamesChangedNotificationGraphQLDto, GameSeriesGraphQLDto> gamesChangedNewSeries(
            List<GamesChangedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return aggregates(
                notifications,
                GamesChangedNotificationGraphQLDto::getNewSeriesId,
                ids -> gameSeriesService.findReadableByIds(ids, principal).values(),
                GameSeries::getId,
                GameSeriesGraphQLDto.class);
    }

    @BatchMapping(typeName = "MemberRemovedNotification", field = "community")
    public Map<MemberRemovedNotificationGraphQLDto, CommunityGraphQLDto> memberRemovedCommunity(
            List<MemberRemovedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return fromEveryKind(
                notifications,
                List.of(
                        leagues(notifications, MemberRemovedNotificationGraphQLDto::getCommunityId, principal),
                        groups(notifications, MemberRemovedNotificationGraphQLDto::getCommunityId, principal),
                        organizations(notifications, MemberRemovedNotificationGraphQLDto::getCommunityId)));
    }

    @BatchMapping(typeName = "MemberRemovedNotification", field = "communityName")
    public Map<MemberRemovedNotificationGraphQLDto, String> memberRemovedCommunityName(
            List<MemberRemovedNotificationGraphQLDto> notifications) {
        return aggregates(
                notifications,
                MemberRemovedNotificationGraphQLDto::getCommunityId,
                communities::findAllById,
                Community::getId,
                Community::getName);
    }

    @BatchMapping(typeName = "MemberRemovedNotification", field = "removedBy")
    public Map<MemberRemovedNotificationGraphQLDto, PersonGraphQLDto> memberRemovedBy(
            List<MemberRemovedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return accountsIfAny(
                notifications, MemberRemovedNotificationGraphQLDto::getActorId, principal, blockedUserContext);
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
    public Map<LeagueArchivedNotificationGraphQLDto, PersonGraphQLDto> leagueArchivedBy(
            List<LeagueArchivedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return accountsIfAny(
                notifications, LeagueArchivedNotificationGraphQLDto::getActorId, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "SeasonStatusChangedNotification", field = "season")
    public Map<SeasonStatusChangedNotificationGraphQLDto, SeasonGraphQLDto> seasonStatusChangedSeason(
            List<SeasonStatusChangedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return seasons(notifications, SeasonStatusChangedNotificationGraphQLDto::getSeasonId, principal);
    }

    @BatchMapping(typeName = "GameScheduledNotification", field = "game")
    public Map<GameScheduledNotificationGraphQLDto, GameGraphQLDto> gameScheduledGame(
            List<GameScheduledNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return games(notifications, GameScheduledNotificationGraphQLDto::getGameId, principal);
    }

    @BatchMapping(typeName = "GameForfeitedNotification", field = "game")
    public Map<GameForfeitedNotificationGraphQLDto, GameGraphQLDto> gameForfeitedGame(
            List<GameForfeitedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return games(notifications, GameForfeitedNotificationGraphQLDto::getGameId, principal);
    }

    @BatchMapping(typeName = "GameIssueReportedNotification", field = "game")
    public Map<GameIssueReportedNotificationGraphQLDto, GameGraphQLDto> gameIssueReportedGame(
            List<GameIssueReportedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return games(notifications, GameIssueReportedNotificationGraphQLDto::getGameId, principal);
    }

    @BatchMapping(typeName = "GameIssueReportedNotification", field = "reporter")
    public Map<GameIssueReportedNotificationGraphQLDto, PersonGraphQLDto> gameIssueReporter(
            List<GameIssueReportedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return personResolver.accounts(
                notifications, GameIssueReportedNotificationGraphQLDto::getReporterId, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "GameIssueReportedNotification", field = "team")
    public Map<GameIssueReportedNotificationGraphQLDto, LeagueTeamGraphQLDto> gameIssueTeam(
            List<GameIssueReportedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return aggregates(
                notifications,
                GameIssueReportedNotificationGraphQLDto::getLeagueTeamId,
                ids -> readableTeams(ids, principal),
                LeagueTeam::getId,
                LeagueTeamGraphQLDto.class);
    }

    @BatchMapping(typeName = "GameIssueReportedNotification", field = "note")
    public Map<GameIssueReportedNotificationGraphQLDto, String> gameIssueNote(
            List<GameIssueReportedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return notesOutsideABlock(
                notifications,
                GameIssueReportedNotificationGraphQLDto::getReporterId,
                GameIssueReportedNotificationGraphQLDto::getNote,
                blockedUserContext);
    }

    @BatchMapping(typeName = "GameResultReportedNotification", field = "game")
    public Map<GameResultReportedNotificationGraphQLDto, GameGraphQLDto> gameResultReportedGame(
            List<GameResultReportedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return games(notifications, GameResultReportedNotificationGraphQLDto::getGameId, principal);
    }

    @BatchMapping(typeName = "GameResultReportedNotification", field = "reporter")
    public Map<GameResultReportedNotificationGraphQLDto, PersonGraphQLDto> gameResultReporter(
            List<GameResultReportedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return personResolver.accounts(
                notifications, GameResultReportedNotificationGraphQLDto::getReporterId, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "GameResultConfirmedNotification", field = "game")
    public Map<GameResultConfirmedNotificationGraphQLDto, GameGraphQLDto> gameResultConfirmedGame(
            List<GameResultConfirmedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return games(notifications, GameResultConfirmedNotificationGraphQLDto::getGameId, principal);
    }

    @BatchMapping(typeName = "GameResultConfirmedNotification", field = "confirmedBy")
    public Map<GameResultConfirmedNotificationGraphQLDto, PersonGraphQLDto> gameResultConfirmedBy(
            List<GameResultConfirmedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return accountsIfAny(
                notifications,
                GameResultConfirmedNotificationGraphQLDto::getConfirmerId,
                principal,
                blockedUserContext);
    }

    @BatchMapping(typeName = "GameResultDisputedNotification", field = "game")
    public Map<GameResultDisputedNotificationGraphQLDto, GameGraphQLDto> gameResultDisputedGame(
            List<GameResultDisputedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return games(notifications, GameResultDisputedNotificationGraphQLDto::getGameId, principal);
    }

    @BatchMapping(typeName = "GameResultDisputedNotification", field = "disputedBy")
    public Map<GameResultDisputedNotificationGraphQLDto, PersonGraphQLDto> gameResultDisputedBy(
            List<GameResultDisputedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return personResolver.accounts(
                notifications,
                GameResultDisputedNotificationGraphQLDto::getDisputedById,
                principal,
                blockedUserContext);
    }

    @BatchMapping(typeName = "GameResultDisputedNotification", field = "note")
    public Map<GameResultDisputedNotificationGraphQLDto, String> gameResultDisputedNote(
            List<GameResultDisputedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return notesOutsideABlock(
                notifications,
                GameResultDisputedNotificationGraphQLDto::getDisputedById,
                GameResultDisputedNotificationGraphQLDto::getNote,
                blockedUserContext);
    }

    @BatchMapping(typeName = "GameResultReopenedNotification", field = "game")
    public Map<GameResultReopenedNotificationGraphQLDto, GameGraphQLDto> gameResultReopenedGame(
            List<GameResultReopenedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return games(notifications, GameResultReopenedNotificationGraphQLDto::getGameId, principal);
    }

    @BatchMapping(typeName = "GameResultReopenedNotification", field = "reopenedBy")
    public Map<GameResultReopenedNotificationGraphQLDto, PersonGraphQLDto> gameResultReopenedBy(
            List<GameResultReopenedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return personResolver.accounts(
                notifications,
                GameResultReopenedNotificationGraphQLDto::getReopenedById,
                principal,
                blockedUserContext);
    }

    private <T> Map<T, PersonGraphQLDto> accountsIfAny(
            List<T> notifications,
            Function<T, Long> userId,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        List<T> byAPerson = notifications.stream()
                .filter(notification -> userId.apply(notification) != null)
                .toList();
        return personResolver.accounts(byAPerson, userId, principal, blockedUserContext);
    }

    private static <T> Map<T, String> notesOutsideABlock(
            List<T> notifications,
            Function<T, Long> writerId,
            Function<T, String> note,
            BlockedUserContext blockedUserContext) {
        BlockedUserContext blocked = BlockedUserContext.orEmpty(blockedUserContext);
        Map<T, String> result = new HashMap<>();
        for (T notification : notifications) {
            Long writer = writerId.apply(notification);
            boolean withheld = writer != null && blocked.isBlocked(writer);
            result.put(notification, withheld ? null : note.apply(notification));
        }
        return result;
    }

    private List<LeagueTeam> readableTeams(Set<Long> teamIds, PlaygroundPrincipal principal) {
        Map<Long, Long> leagueIdByTeamId = leagueTeamService.findLeagueIdByTeamId(teamIds);
        Set<Long> readableLeagueIds =
                leagueService.readableLeagueIds(new HashSet<>(leagueIdByTeamId.values()), principal);
        return leagueTeamService.findAllByIds(teamIds).stream()
                .filter(team -> readableLeagueIds.contains(leagueIdByTeamId.get(team.getId())))
                .toList();
    }

    private <T> Map<T, GameGraphQLDto> games(
            List<T> notifications, Function<T, Long> gameId, PlaygroundPrincipal principal) {
        Set<Long> ids = collectIds(notifications, gameId);
        Map<Long, GameGraphQLDto> byId = new HashMap<>();
        if (!ids.isEmpty()) {
            byId.putAll(gameGraphQLDtoFactory.createMap(gameService
                    .getGames(ids, Scrollable.ofSize(ids.size()), principal)
                    .getContent()));
        }
        return bySource(notifications, gameId, byId);
    }

    private <T> Map<T, LeagueGraphQLDto> leagues(
            List<T> notifications, Function<T, Long> leagueId, PlaygroundPrincipal principal) {
        return aggregates(
                notifications,
                leagueId,
                ids -> leagueService.findReadableByIds(ids, principal),
                League::getId,
                LeagueGraphQLDto.class);
    }

    private <T> Map<T, GroupGraphQLDto> groups(
            List<T> notifications, Function<T, Long> groupId, PlaygroundPrincipal principal) {
        return aggregates(
                notifications,
                groupId,
                ids -> groupService.findReadableByIds(ids, principal).values(),
                Group::getId,
                GroupGraphQLDto.class);
    }

    private <T> Map<T, SeasonGraphQLDto> seasons(
            List<T> notifications, Function<T, Long> seasonId, PlaygroundPrincipal principal) {
        return aggregates(
                notifications, seasonId, ids -> readableSeasons(ids, principal), Season::getId, SeasonGraphQLDto.class);
    }

    private <T> Map<T, OrganizationGraphQLDto> organizations(List<T> notifications, Function<T, Long> organizationId) {
        return aggregates(
                notifications,
                organizationId,
                organizationService::findAllByIds,
                Organization::getId,
                OrganizationGraphQLDto.class);
    }

    private List<Season> readableSeasons(Set<Long> seasonIds, PlaygroundPrincipal principal) {
        List<Season> seasons = seasonRepository.findAllById(seasonIds);
        Set<Long> leagueIds = collectIds(seasons, Season::getLeagueId);
        Set<Long> readableLeagueIds = new HashSet<>();
        for (League league : leagueService.findReadableByIds(leagueIds, principal)) {
            readableLeagueIds.add(league.getId());
        }
        return seasons.stream()
                .filter(season -> readableLeagueIds.contains(season.getLeagueId()))
                .toList();
    }

    private <T> Map<T, String> leagueNames(List<T> notifications, Function<T, Long> leagueId) {
        return aggregates(notifications, leagueId, leagueService::findAllByIds, League::getId, League::getName);
    }

    private static <T, V> Map<T, V> fromEveryKind(List<T> notifications, List<Map<T, ? extends V>> kinds) {
        Map<T, V> result = new HashMap<>();
        for (T notification : notifications) {
            result.put(
                    notification,
                    kinds.stream()
                            .<V>map(kind -> kind.get(notification))
                            .filter(Objects::nonNull)
                            .findFirst()
                            .orElse(null));
        }
        return result;
    }

    private <T> Map<T, CommunityPreviewGraphQLDto> communityPreviews(
            List<T> notifications, Function<T, Long> communityId) {
        return aggregates(
                notifications, communityId, communities::findAllById, Community::getId, CommunityPreviewGraphQLDto::of);
    }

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
