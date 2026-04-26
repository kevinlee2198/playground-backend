package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameOutcome;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameViewerRole;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.service.GameOutcomeService;
import com.wilton.playground.league.competition.controller.dto.GameResultGraphQLDto;
import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.repository.GameResultRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.security.LeaguePrincipalAttributes;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.web.bind.annotation.RestController;

/**
 * League-module contributions to the core-owned {@code Game} type for GameResult-backed fields.
 * Lives next to {@link GameContextLeagueContributor} (which handles {@code Game.league} +
 * {@code Game.season}) and complements it with the result-flow resolvers shipped in PR 7.
 */
@RestController
public class GameResultSchemaContributor {

    private static final String GAME_RESULT_RESOURCE_KIND = "game_result";

    private final GameResultRepository gameResultRepository;
    private final LeagueRepository leagueRepository;
    private final TeamInstanceRepository teamInstanceRepository;
    private final GameOutcomeService gameOutcomeService;
    private final LeaguePermissionContext permissionContext;
    private final LeaguePrincipalAttributes principalAttributes;
    private final PlaygroundUserService playgroundUserService;
    private final ConversionService conversionService;

    @Autowired
    public GameResultSchemaContributor(
            GameResultRepository gameResultRepository,
            LeagueRepository leagueRepository,
            TeamInstanceRepository teamInstanceRepository,
            GameOutcomeService gameOutcomeService,
            LeaguePermissionContext permissionContext,
            LeaguePrincipalAttributes principalAttributes,
            PlaygroundUserService playgroundUserService,
            ConversionService conversionService) {
        this.gameResultRepository = gameResultRepository;
        this.leagueRepository = leagueRepository;
        this.teamInstanceRepository = teamInstanceRepository;
        this.gameOutcomeService = gameOutcomeService;
        this.permissionContext = permissionContext;
        this.principalAttributes = principalAttributes;
        this.playgroundUserService = playgroundUserService;
        this.conversionService = conversionService;
    }

    @BatchMapping(typeName = "Game", field = "result")
    public Map<GameGraphQLDto, GameResultGraphQLDto> result(List<GameGraphQLDto> games) {
        Map<GameGraphQLDto, GameResultGraphQLDto> out = new HashMap<>();
        Set<Long> gameIds = new HashSet<>();
        for (GameGraphQLDto game : games) {
            gameIds.add(game.getId());
        }
        Map<Long, GameResultGraphQLDto> resultsById = new HashMap<>();
        for (GameResult row : gameResultRepository.findAllByIdIn(gameIds)) {
            resultsById.put(row.getId(), conversionService.convert(row, GameResultGraphQLDto.class));
        }
        for (GameGraphQLDto game : games) {
            out.put(game, resultsById.get(game.getId()));
        }
        return out;
    }

    @BatchMapping(typeName = "Game", field = "sportAllowsDraws")
    public Map<GameGraphQLDto, Boolean> sportAllowsDraws(List<GameGraphQLDto> games) {
        Map<GameGraphQLDto, Boolean> out = new HashMap<>();
        for (GameGraphQLDto game : games) {
            out.put(game, isDrawCapable(game.getSportType()));
        }
        return out;
    }

    @BatchMapping(typeName = "Game", field = "outcome")
    public Map<GameGraphQLDto, GameOutcome> outcome(List<GameGraphQLDto> games) {
        Map<GameGraphQLDto, GameOutcome> out = new HashMap<>();

        Set<Long> gameIds = new HashSet<>();
        for (GameGraphQLDto game : games) {
            gameIds.add(game.getId());
        }

        Map<Long, GameResult> resultsById = new HashMap<>();
        for (GameResult row : gameResultRepository.findAllByIdIn(gameIds)) {
            resultsById.put(row.getId(), row);
        }

        Map<Long, Optional<Long>> winnersByGameId = gameOutcomeService.getGameWinners(gameIds);

        for (GameGraphQLDto game : games) {
            if (game.getGameStatus() == GameStatus.FORFEITED) {
                out.put(game, GameOutcome.FORFEITED);
                continue;
            }
            GameResult result = resultsById.get(game.getId());
            if (result == null) {
                Optional<Long> winner = winnersByGameId.getOrDefault(game.getId(), Optional.empty());
                out.put(game, winner.isPresent() ? GameOutcome.SCORE_ENTERED : GameOutcome.NOT_REPORTED);
                continue;
            }
            if (result.getConfirmedAt() == null) {
                out.put(game, GameOutcome.REPORTED_AWAITING_CONFIRM);
                continue;
            }
            // Confirmed result. A confirmed row whose forfeitWinnerTeamInstanceId is set was
            // produced by `forfeitGame`, but that path also sets gameStatus = FORFEITED, which
            // is handled above. So a confirmed non-forfeit row carries a score-derived winner.
            Optional<Long> winner = winnersByGameId.getOrDefault(game.getId(), Optional.empty());
            if (winner.isPresent()) {
                out.put(game, GameOutcome.CONFIRMED_WIN);
            } else if (isDrawCapable(game.getSportType())) {
                out.put(game, GameOutcome.CONFIRMED_DRAW);
            } else {
                // Non-draw sport with a confirmed row but no derivable winner — should not
                // happen because `report` rejects ScoreNotEntered. Treat as CONFIRMED_WIN to
                // avoid leaking an impossible state to clients.
                out.put(game, GameOutcome.CONFIRMED_WIN);
            }
        }
        return out;
    }

    private static boolean isDrawCapable(SportType sport) {
        // None of the six currently implemented sports allow draws (D4 in PR 7 design).
        // SOFTBALL and SWIM have no metadata yet; default to false until added.
        return switch (sport) {
            case BASKETBALL, FOOTBALL, BASEBALL, TENNIS, VOLLEYBALL, PICKLEBALL, SOFTBALL, SWIM -> false;
        };
    }

    @BatchMapping(typeName = "Game", field = "viewerGameRole")
    public Map<GameGraphQLDto, GameViewerRole> viewerGameRole(
            List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<GameGraphQLDto, GameViewerRole> out = new HashMap<>();
        if (principal == null || SecurityConstants.ANONYMOUS_USER_ID.equals(principal.id())) {
            for (GameGraphQLDto game : games) {
                out.put(game, null);
            }
            return out;
        }

        Set<Long> leagueIds = new HashSet<>();
        Set<Long> leagueGameIds = new HashSet<>();
        for (GameGraphQLDto game : games) {
            if (game.getLeagueId() != null) {
                leagueIds.add(game.getLeagueId());
                leagueGameIds.add(game.getId());
            }
        }

        if (leagueGameIds.isEmpty()) {
            for (GameGraphQLDto game : games) {
                out.put(game, GameViewerRole.SPECTATOR);
            }
            return out;
        }

        Map<Long, League> leaguesById = new HashMap<>();
        for (League league : leagueRepository.findAllById(leagueIds)) {
            leaguesById.put(league.getId(), league);
        }

        Map<Long, List<Long>> sourceTeamIdsByGameId = new HashMap<>();
        for (TeamInstance ti : teamInstanceRepository.findByGame_IdIn(leagueGameIds)) {
            if (ti.getSourceTeamId() != null) {
                sourceTeamIdsByGameId
                        .computeIfAbsent(ti.getGame().getId(), _ -> new ArrayList<>())
                        .add(ti.getSourceTeamId());
            }
        }

        Set<Long> participantGameIds =
                teamInstanceRepository.findGameIdsWhereUserIsRosterMember(leagueGameIds, principal.id());

        Set<Long> orgAdminIds = principal.getAttribute(
                LeaguePrincipalAttributes.ATTR_ORG_ADMIN_IDS,
                () -> principalAttributes.loadOrgAdminIds(principal.id()));
        Map<Long, LeagueRole> leagueRoles = principal.getAttribute(
                LeaguePrincipalAttributes.ATTR_LEAGUE_ROLES, () -> principalAttributes.loadLeagueRoles(principal.id()));
        Set<Long> captainOfLeagueTeamIds = principal.getAttribute(
                LeaguePrincipalAttributes.ATTR_CAPTAIN_OF_LEAGUE_TEAM_IDS,
                () -> principalAttributes.loadCaptainOfLeagueTeamIds(principal.id()));

        for (GameGraphQLDto game : games) {
            if (game.getLeagueId() == null) {
                out.put(game, GameViewerRole.SPECTATOR);
                continue;
            }
            League league = leaguesById.get(game.getLeagueId());
            if (league == null) {
                out.put(game, GameViewerRole.SPECTATOR);
                continue;
            }
            boolean isOrgAdmin = orgAdminIds.contains(league.getOrganizationId());
            boolean isLeagueAdmin = LeagueRole.ADMIN == leagueRoles.get(league.getId());
            if (isOrgAdmin || isLeagueAdmin) {
                out.put(game, GameViewerRole.ADMIN);
                continue;
            }
            List<Long> sourceTeamIds = sourceTeamIdsByGameId.getOrDefault(game.getId(), List.of());
            if (sourceTeamIds.stream().anyMatch(captainOfLeagueTeamIds::contains)) {
                out.put(game, GameViewerRole.CAPTAIN);
                continue;
            }
            if (participantGameIds.contains(game.getId())) {
                out.put(game, GameViewerRole.PARTICIPANT);
                continue;
            }
            out.put(game, GameViewerRole.SPECTATOR);
        }
        return out;
    }

    @BatchMapping(typeName = "Game", field = "viewerCanReportResult")
    public Map<GameGraphQLDto, Boolean> viewerCanReportResult(
            List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return checkAction(games, principal, PlaygroundResourceAction.REPORT);
    }

    @BatchMapping(typeName = "Game", field = "viewerCanConfirmResult")
    public Map<GameGraphQLDto, Boolean> viewerCanConfirmResult(
            List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return checkAction(games, principal, PlaygroundResourceAction.CONFIRM);
    }

    /**
     * Per-game Cerbos check. Bulk-loads Leagues and TeamInstances in two queries, then loops
     * over games to call Cerbos once per game. Future optimisation: batch the Cerbos call once
     * the SDK exposes a multi-resource form here.
     */
    private Map<GameGraphQLDto, Boolean> checkAction(
            List<GameGraphQLDto> games, PlaygroundPrincipal principal, PlaygroundResourceAction action) {
        Map<GameGraphQLDto, Boolean> out = new HashMap<>();
        if (principal == null || SecurityConstants.ANONYMOUS_USER_ID.equals(principal.id())) {
            for (GameGraphQLDto game : games) {
                out.put(game, false);
            }
            return out;
        }

        Set<Long> leagueIds = new HashSet<>();
        Set<Long> gameIdsForLeagueGames = new HashSet<>();
        for (GameGraphQLDto game : games) {
            if (game.getLeagueId() != null) {
                leagueIds.add(game.getLeagueId());
                gameIdsForLeagueGames.add(game.getId());
            }
        }

        Map<Long, League> leaguesById = new HashMap<>();
        for (League league : leagueRepository.findAllById(leagueIds)) {
            leaguesById.put(league.getId(), league);
        }

        Map<Long, List<Long>> sourceTeamIdsByGameId = new HashMap<>();
        for (TeamInstance ti : teamInstanceRepository.findByGame_IdIn(gameIdsForLeagueGames)) {
            if (ti.getSourceTeamId() != null) {
                sourceTeamIdsByGameId
                        .computeIfAbsent(ti.getGame().getId(), _ -> new ArrayList<>())
                        .add(ti.getSourceTeamId());
            }
        }

        for (GameGraphQLDto game : games) {
            if (game.getLeagueId() == null) {
                out.put(game, false);
                continue;
            }
            League league = leaguesById.get(game.getLeagueId());
            if (league == null) {
                out.put(game, false);
                continue;
            }
            PermissionResource resource = gameResultResource(
                    game.getId(), league, sourceTeamIdsByGameId.getOrDefault(game.getId(), List.of()));
            out.put(game, permissionContext.isAllowed(principal, resource, action));
        }
        return out;
    }

    @BatchMapping(typeName = "GameResult", field = "reportedBy")
    public Map<GameResultGraphQLDto, UserGraphQLDto> reportedBy(
            List<GameResultGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return BatchUserResolver.resolveBatch(
                sources, GameResultGraphQLDto::getReportedById, principal, playgroundUserService, conversionService);
    }

    @BatchMapping(typeName = "GameResult", field = "confirmedBy")
    public Map<GameResultGraphQLDto, UserGraphQLDto> confirmedBy(
            List<GameResultGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return BatchUserResolver.resolveBatch(
                sources, GameResultGraphQLDto::getConfirmedById, principal, playgroundUserService, conversionService);
    }

    @BatchMapping(typeName = "GameResult", field = "forfeitWinnerTeamInstance")
    public Map<GameResultGraphQLDto, TeamInstanceGraphQLDto> forfeitWinnerTeamInstance(
            List<GameResultGraphQLDto> sources) {
        Map<GameResultGraphQLDto, TeamInstanceGraphQLDto> out = new HashMap<>();
        Set<Long> tiIds = new HashSet<>();
        for (GameResultGraphQLDto source : sources) {
            if (source.getForfeitWinnerTeamInstanceId() != null) {
                tiIds.add(source.getForfeitWinnerTeamInstanceId());
            }
        }
        Map<Long, TeamInstanceGraphQLDto> byId = new HashMap<>();
        if (!tiIds.isEmpty()) {
            for (TeamInstance ti : teamInstanceRepository.findAllById(tiIds)) {
                byId.put(ti.getId(), conversionService.convert(ti, TeamInstanceGraphQLDto.class));
            }
        }
        for (GameResultGraphQLDto source : sources) {
            out.put(source, byId.get(source.getForfeitWinnerTeamInstanceId()));
        }
        return out;
    }

    private PermissionResource gameResultResource(Long gameId, League league, List<Long> sourceTeamIds) {
        Map<String, PermissionAttribute> attrs = new HashMap<>();
        attrs.put("leagueId", PermissionAttribute.stringValue(league.getId().toString()));
        attrs.put(
                "organizationId",
                PermissionAttribute.stringValue(league.getOrganizationId().toString()));
        attrs.put(
                "leagueVisibility",
                PermissionAttribute.stringValue(league.getVisibility().name()));
        List<PermissionAttribute> teamIdAttrs = sourceTeamIds.stream()
                .filter(Objects::nonNull)
                .map(id -> PermissionAttribute.stringValue(id.toString()))
                .toList();
        attrs.put("teamIds", PermissionAttribute.listValue(teamIdAttrs));
        return PermissionResource.builder()
                .kind(GAME_RESULT_RESOURCE_KIND)
                .id(gameId.toString())
                .attributes(attrs)
                .build();
    }
}
