package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueGameRole;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.security.CommunityRoles;
import com.wilton.playground.league.security.LeaguePrincipalAttributes;
import com.wilton.playground.league.shared.domain.MembershipRole;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ViewerLeagueRoleContributor {

    private final LeagueRepository leagueRepository;
    private final LeagueService leagueService;
    private final GameSideRepository gameSideRepository;
    private final LeaguePrincipalAttributes principalAttributes;

    @Autowired
    ViewerLeagueRoleContributor(
            LeagueRepository leagueRepository,
            LeagueService leagueService,
            GameSideRepository gameSideRepository,
            LeaguePrincipalAttributes principalAttributes) {
        this.leagueRepository = leagueRepository;
        this.leagueService = leagueService;
        this.gameSideRepository = gameSideRepository;
        this.principalAttributes = principalAttributes;
    }

    @BatchMapping(typeName = "Game", field = "viewerLeagueRole")
    public Map<GameGraphQLDto, LeagueGameRole> viewerLeagueRole(
            List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<GameGraphQLDto, LeagueGameRole> out = new HashMap<>();
        for (GameGraphQLDto game : games) {
            out.put(game, null);
        }
        if (principal == null) {
            return out;
        }

        LeagueGameContext ctx = loadLeagueGameContext(games);
        Set<Long> readableLeagueIds =
                leagueService.readableLeagueIds(ctx.leaguesById().keySet(), principal);
        if (readableLeagueIds.isEmpty()) {
            return out;
        }
        Map<Long, List<Long>> leagueTeamIdsByGameId = ctx.leagueTeamIdsByGameId();

        Set<Long> participantGameIds =
                gameSideRepository.findGameIdsWhereUserIsRosterMember(ctx.leagueGameIds(), principal.id());

        CommunityRoles roles = principalAttributes.communityRoles(principal);
        Set<Long> captainOfLeagueTeamIds = principalAttributes.captainOfLeagueTeamIds(principal);

        for (GameGraphQLDto game : games) {
            if (game.getLeagueId() == null || !readableLeagueIds.contains(game.getLeagueId())) {
                continue;
            }
            MembershipRole role = roles.leagueRoles().get(game.getLeagueId());
            if (role == null) {
                continue;
            }
            if (role == MembershipRole.ADMIN) {
                out.put(game, LeagueGameRole.ADMIN);
                continue;
            }
            List<Long> leagueTeamIds = leagueTeamIdsByGameId.getOrDefault(game.getId(), List.of());
            if (leagueTeamIds.stream().anyMatch(captainOfLeagueTeamIds::contains)) {
                out.put(game, LeagueGameRole.CAPTAIN);
            } else if (participantGameIds.contains(game.getId())) {
                out.put(game, LeagueGameRole.PARTICIPANT);
            }
        }
        return out;
    }

    private record LeagueGameContext(
            Set<Long> leagueGameIds, Map<Long, League> leaguesById, Map<Long, List<Long>> leagueTeamIdsByGameId) {}

    private LeagueGameContext loadLeagueGameContext(List<GameGraphQLDto> games) {
        Set<Long> leagueIds = new HashSet<>();
        Set<Long> leagueGameIds = new HashSet<>();
        for (GameGraphQLDto game : games) {
            if (game.getLeagueId() != null) {
                leagueIds.add(game.getLeagueId());
                leagueGameIds.add(game.getId());
            }
        }

        Map<Long, League> leaguesById = new HashMap<>();
        for (League league : leagueRepository.findAllById(leagueIds)) {
            leaguesById.put(league.getId(), league);
        }

        Map<Long, List<Long>> leagueTeamIdsByGameId = new HashMap<>();
        for (GameSide side : gameSideRepository.findByGame_IdIn(leagueGameIds)) {
            if (side.getLeagueTeamId() != null) {
                leagueTeamIdsByGameId
                        .computeIfAbsent(side.getGame().getId(), _ -> new ArrayList<>())
                        .add(side.getLeagueTeamId());
            }
        }

        return new LeagueGameContext(leagueGameIds, leaguesById, leagueTeamIdsByGameId);
    }
}
