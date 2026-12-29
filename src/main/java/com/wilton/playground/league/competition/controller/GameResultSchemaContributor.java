package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameSideGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.domain.score.GameScoreResult;
import com.wilton.playground.core.domain.score.GameScoreResult.Tie;
import com.wilton.playground.core.domain.score.GameScoreResult.Winner;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.service.GameScoreService;
import com.wilton.playground.league.competition.controller.dto.GameResultGraphQLDto;
import com.wilton.playground.league.competition.domain.GameOutcome;
import com.wilton.playground.league.competition.domain.GameOutcomes;
import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueGameRole;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.repository.GameResultRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.security.LeaguePrincipalAttributes;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.web.bind.annotation.RestController;

@RestController
class GameResultSchemaContributor {

    private final GameResultRepository gameResultRepository;
    private final LeagueRepository leagueRepository;
    private final LeagueService leagueService;
    private final GameSideRepository gameSideRepository;
    private final GameScoreService gameScoreService;
    private final LeaguePrincipalAttributes principalAttributes;
    private final PlaygroundUserService playgroundUserService;
    private final ConversionService conversionService;

    @Autowired
    GameResultSchemaContributor(
            GameResultRepository gameResultRepository,
            LeagueRepository leagueRepository,
            LeagueService leagueService,
            GameSideRepository gameSideRepository,
            GameScoreService gameScoreService,
            LeaguePrincipalAttributes principalAttributes,
            PlaygroundUserService playgroundUserService,
            ConversionService conversionService) {
        this.gameResultRepository = gameResultRepository;
        this.leagueRepository = leagueRepository;
        this.leagueService = leagueService;
        this.gameSideRepository = gameSideRepository;
        this.gameScoreService = gameScoreService;
        this.principalAttributes = principalAttributes;
        this.playgroundUserService = playgroundUserService;
        this.conversionService = conversionService;
    }

    @BatchMapping(typeName = "Game", field = "result")
    public Map<GameGraphQLDto, GameResultGraphQLDto> result(
            List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<GameGraphQLDto, GameResultGraphQLDto> out = new HashMap<>();
        Map<Long, GameResultGraphQLDto> resultsById = new HashMap<>();
        Set<Long> readableGameIds = readableLeagueGameIds(games, principal);
        if (!readableGameIds.isEmpty()) {
            for (GameResult row : gameResultRepository.findAllByIdIn(readableGameIds)) {
                resultsById.put(row.getId(), conversionService.convert(row, GameResultGraphQLDto.class));
            }
        }
        for (GameGraphQLDto game : games) {
            out.put(game, resultsById.get(game.getId()));
        }
        return out;
    }

    private Set<Long> readableLeagueGameIds(List<GameGraphQLDto> games, PlaygroundPrincipal principal) {
        Set<Long> leagueIds = new HashSet<>();
        for (GameGraphQLDto game : games) {
            if (game.getLeagueId() != null) {
                leagueIds.add(game.getLeagueId());
            }
        }
        Set<Long> readableGameIds = new HashSet<>();
        if (leagueIds.isEmpty()) {
            return readableGameIds;
        }
        Set<Long> readableLeagueIds = leagueService.readableLeagueIds(leagueIds, principal);
        for (GameGraphQLDto game : games) {
            if (game.getLeagueId() != null && readableLeagueIds.contains(game.getLeagueId())) {
                readableGameIds.add(game.getId());
            }
        }
        return readableGameIds;
    }

    @BatchMapping(typeName = "Game", field = "outcome")
    public Map<GameGraphQLDto, GameOutcome> outcome(
            List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<GameGraphQLDto, GameOutcome> out = new HashMap<>();

        Set<Long> gameIds = new HashSet<>();
        for (GameGraphQLDto game : games) {
            gameIds.add(game.getId());
        }

        Map<Long, GameResult> resultsById = new HashMap<>();
        Set<Long> readableGameIds = readableLeagueGameIds(games, principal);
        if (!readableGameIds.isEmpty()) {
            for (GameResult row : gameResultRepository.findAllByIdIn(readableGameIds)) {
                resultsById.put(row.getId(), row);
            }
        }

        Map<Long, GameScoreResult> scoreResults = gameScoreService.resultsOf(gameIds);

        for (GameGraphQLDto game : games) {
            GameScoreResult score = scoreResults.get(game.getId());
            boolean scoreEntered = score instanceof Winner || score instanceof Tie;
            out.put(game, GameOutcomes.derive(game.getGameStatus(), resultsById.get(game.getId()), scoreEntered));
        }
        return out;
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
        Map<Long, League> leaguesById = ctx.leaguesById();
        Set<Long> readableLeagueIds = leagueService.readableLeagueIds(leaguesById.keySet(), principal);
        if (readableLeagueIds.isEmpty()) {
            return out;
        }
        Map<Long, List<Long>> leagueTeamIdsByGameId = ctx.leagueTeamIdsByGameId();

        Set<Long> participantGameIds =
                gameSideRepository.findGameIdsWhereUserIsRosterMember(ctx.leagueGameIds(), principal.id());

        Set<Long> orgAdminIds = principal.getAttribute(
                LeaguePrincipalAttributes.ATTR_ORG_ADMIN_IDS,
                () -> principalAttributes.loadOrgAdminIds(principal.id()));
        Map<Long, LeagueRole> leagueRoles = principal.getAttribute(
                LeaguePrincipalAttributes.ATTR_LEAGUE_ROLES, () -> principalAttributes.loadLeagueRoles(principal.id()));
        Set<Long> captainOfLeagueTeamIds = principal.getAttribute(
                LeaguePrincipalAttributes.ATTR_CAPTAIN_OF_LEAGUE_TEAM_IDS,
                () -> principalAttributes.loadCaptainOfLeagueTeamIds(principal.id()));

        for (GameGraphQLDto game : games) {
            if (game.getLeagueId() == null || !readableLeagueIds.contains(game.getLeagueId())) {
                continue;
            }
            League league = leaguesById.get(game.getLeagueId());
            boolean isOrgAdmin = league.getOrganizationId() != null && orgAdminIds.contains(league.getOrganizationId());
            boolean isLeagueAdmin = LeagueRole.ADMIN == leagueRoles.get(league.getId());
            if (isOrgAdmin || isLeagueAdmin) {
                out.put(game, LeagueGameRole.ADMIN);
                continue;
            }
            if (!leagueRoles.containsKey(league.getId())) {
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

    @BatchMapping(typeName = "GameResult", field = "reportedBy")
    public Map<GameResultGraphQLDto, UserGraphQLDto> reportedBy(
            List<GameResultGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return BatchUserResolver.resolveBatch(
                sources, GameResultGraphQLDto::reportedById, principal, playgroundUserService, conversionService);
    }

    @BatchMapping(typeName = "GameResult", field = "confirmedBy")
    public Map<GameResultGraphQLDto, UserGraphQLDto> confirmedBy(
            List<GameResultGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return BatchUserResolver.resolveBatch(
                sources, GameResultGraphQLDto::confirmedById, principal, playgroundUserService, conversionService);
    }

    @BatchMapping(typeName = "GameResult", field = "winnerTeamInstance")
    public Map<GameResultGraphQLDto, TeamInstanceGraphQLDto> winnerTeamInstance(List<GameResultGraphQLDto> sources) {
        return winners(
                sources,
                gameSideRepository::findAllById,
                side -> conversionService.convert(side, TeamInstanceGraphQLDto.class));
    }

    @BatchMapping(typeName = "GameResult", field = "winnerSide")
    public Map<GameResultGraphQLDto, GameSideGraphQLDto> winnerSide(List<GameResultGraphQLDto> sources) {
        return winners(
                sources,
                gameSideRepository::findByIdIn,
                side -> GameSideGraphQLDto.of(side, side.getGame().getSportType()));
    }

    private <T> Map<GameResultGraphQLDto, T> winners(
            List<GameResultGraphQLDto> sources,
            Function<Set<Long>, List<GameSide>> sidesByIds,
            Function<GameSide, T> asShown) {
        Set<Long> scoredGameIds = new HashSet<>();
        for (GameResultGraphQLDto source : sources) {
            if (source.forfeitWinnerTeamInstanceId() == null) {
                scoredGameIds.add(source.id());
            }
        }
        Map<Long, GameScoreResult> scoreResults =
                scoredGameIds.isEmpty() ? Map.of() : gameScoreService.resultsOf(scoredGameIds);

        Map<GameResultGraphQLDto, Long> winnerIdBySource = new HashMap<>();
        Set<Long> winnerIds = new HashSet<>();
        for (GameResultGraphQLDto source : sources) {
            Long winnerId = source.forfeitWinnerTeamInstanceId();
            if (winnerId == null && scoreResults.get(source.id()) instanceof Winner(Long sideId)) {
                winnerId = sideId;
            }
            winnerIdBySource.put(source, winnerId);
            if (winnerId != null) {
                winnerIds.add(winnerId);
            }
        }

        Map<Long, T> byId = new HashMap<>();
        if (!winnerIds.isEmpty()) {
            for (GameSide side : sidesByIds.apply(winnerIds)) {
                byId.put(side.getId(), asShown.apply(side));
            }
        }
        Map<GameResultGraphQLDto, T> out = new HashMap<>();
        for (GameResultGraphQLDto source : sources) {
            Long winnerId = winnerIdBySource.get(source);
            out.put(source, winnerId == null ? null : byId.get(winnerId));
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
