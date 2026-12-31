package com.wilton.playground.league.shared.controller;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.competition.controller.dto.LeagueTeamGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueTeamPlayerGraphQLDto;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamPlayer;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.LeagueTeamPlayerService;
import com.wilton.playground.league.competition.service.LeagueTeamService;
import com.wilton.playground.notification.controller.dto.TeamPlayerJoinedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.TeamPlayerLeftNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.TeamPlayerNotificationGraphQLDto;
import com.wilton.playground.user.controller.dto.PersonGraphQLDto;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.web.bind.annotation.RestController;

@RestController
class TeamPlayerNotificationController {

    private final LeagueTeamPlayerService playerService;
    private final LeagueTeamService leagueTeamService;
    private final LeagueService leagueService;
    private final PersonResolver personResolver;
    private final ConversionService conversionService;

    @Autowired
    TeamPlayerNotificationController(
            LeagueTeamPlayerService playerService,
            LeagueTeamService leagueTeamService,
            LeagueService leagueService,
            PersonResolver personResolver,
            ConversionService conversionService) {
        this.playerService = playerService;
        this.leagueTeamService = leagueTeamService;
        this.leagueService = leagueService;
        this.personResolver = personResolver;
        this.conversionService = conversionService;
    }

    @BatchMapping(typeName = "TeamPlayerJoinedNotification", field = "team")
    public Map<TeamPlayerJoinedNotificationGraphQLDto, LeagueTeamGraphQLDto> joinedTeam(
            List<TeamPlayerJoinedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return teams(notifications, principal);
    }

    @BatchMapping(typeName = "TeamPlayerJoinedNotification", field = "player")
    public Map<TeamPlayerJoinedNotificationGraphQLDto, LeagueTeamPlayerGraphQLDto> joinedPlayer(
            List<TeamPlayerJoinedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return players(notifications, principal);
    }

    @BatchMapping(typeName = "TeamPlayerJoinedNotification", field = "by")
    public Map<TeamPlayerJoinedNotificationGraphQLDto, PersonGraphQLDto> joinedBy(
            List<TeamPlayerJoinedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return personResolver.accounts(
                notifications, TeamPlayerNotificationGraphQLDto::getActorId, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "TeamPlayerLeftNotification", field = "team")
    public Map<TeamPlayerLeftNotificationGraphQLDto, LeagueTeamGraphQLDto> leftTeam(
            List<TeamPlayerLeftNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return teams(notifications, principal);
    }

    @BatchMapping(typeName = "TeamPlayerLeftNotification", field = "player")
    public Map<TeamPlayerLeftNotificationGraphQLDto, LeagueTeamPlayerGraphQLDto> leftPlayer(
            List<TeamPlayerLeftNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return players(notifications, principal);
    }

    @BatchMapping(typeName = "TeamPlayerLeftNotification", field = "by")
    public Map<TeamPlayerLeftNotificationGraphQLDto, PersonGraphQLDto> leftBy(
            List<TeamPlayerLeftNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return personResolver.accounts(
                notifications, TeamPlayerNotificationGraphQLDto::getActorId, principal, blockedUserContext);
    }

    private <T extends TeamPlayerNotificationGraphQLDto> Map<T, LeagueTeamGraphQLDto> teams(
            List<T> notifications, PlaygroundPrincipal principal) {
        Map<Long, LeagueTeamPlayer> players = readablePlayers(notifications, principal);
        Map<Long, LeagueTeamGraphQLDto> teams = new HashMap<>();
        for (LeagueTeam team : leagueTeamService.findAllByIds(teamIdsOf(players))) {
            teams.put(team.getId(), conversionService.convert(team, LeagueTeamGraphQLDto.class));
        }
        Map<T, LeagueTeamGraphQLDto> result = new HashMap<>();
        for (T notification : notifications) {
            LeagueTeamPlayer player = players.get(notification.getTeamPlayerId());
            result.put(notification, player == null ? null : teams.get(player.getTeamId()));
        }
        return result;
    }

    private <T extends TeamPlayerNotificationGraphQLDto> Map<T, LeagueTeamPlayerGraphQLDto> players(
            List<T> notifications, PlaygroundPrincipal principal) {
        Map<Long, LeagueTeamPlayer> players = readablePlayers(notifications, principal);
        Map<T, LeagueTeamPlayerGraphQLDto> result = new HashMap<>();
        for (T notification : notifications) {
            LeagueTeamPlayer player = players.get(notification.getTeamPlayerId());
            result.put(notification, player == null ? null : LeagueTeamPlayerGraphQLDto.of(player));
        }
        return result;
    }

    private Map<Long, LeagueTeamPlayer> readablePlayers(
            List<? extends TeamPlayerNotificationGraphQLDto> notifications, PlaygroundPrincipal principal) {
        Map<Long, LeagueTeamPlayer> players = playerService.findAllByIds(notifications.stream()
                .map(TeamPlayerNotificationGraphQLDto::getTeamPlayerId)
                .collect(Collectors.toSet()));
        Map<Long, Long> leagueByTeam = leagueTeamService.findLeagueIdByTeamId(teamIdsOf(players));
        Set<Long> readable = leagueService.readableLeagueIds(new HashSet<>(leagueByTeam.values()), principal);
        return players.values().stream()
                .filter(player -> readable.contains(leagueByTeam.get(player.getTeamId())))
                .collect(Collectors.toMap(LeagueTeamPlayer::getId, player -> player));
    }

    private static Set<Long> teamIdsOf(Map<Long, LeagueTeamPlayer> players) {
        return players.values().stream().map(LeagueTeamPlayer::getTeamId).collect(Collectors.toSet());
    }
}
