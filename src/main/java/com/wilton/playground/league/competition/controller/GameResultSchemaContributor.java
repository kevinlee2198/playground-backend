package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameViewerCanGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.service.GameOutcomeService;
import com.wilton.playground.league.competition.controller.dto.GameResultGraphQLDto;
import com.wilton.playground.league.competition.domain.GameOutcome;
import com.wilton.playground.league.competition.domain.GameOutcomes;
import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueGameRole;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.repository.GameResultRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.service.GameResultService;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.dto.LeagueGameCapabilities;
import com.wilton.playground.league.security.LeaguePrincipalAttributes;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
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

    private final GameResultRepository gameResultRepository;
    private final LeagueRepository leagueRepository;
    private final LeagueService leagueService;
    private final TeamInstanceRepository teamInstanceRepository;
    private final GameOutcomeService gameOutcomeService;
    private final GameResultService gameResultService;
    private final LeaguePrincipalAttributes principalAttributes;
    private final PlaygroundUserService playgroundUserService;
    private final ConversionService conversionService;

    @Autowired
    public GameResultSchemaContributor(
            GameResultRepository gameResultRepository,
            LeagueRepository leagueRepository,
            LeagueService leagueService,
            TeamInstanceRepository teamInstanceRepository,
            GameOutcomeService gameOutcomeService,
            GameResultService gameResultService,
            LeaguePrincipalAttributes principalAttributes,
            PlaygroundUserService playgroundUserService,
            ConversionService conversionService) {
        this.gameResultRepository = gameResultRepository;
        this.leagueRepository = leagueRepository;
        this.leagueService = leagueService;
        this.teamInstanceRepository = teamInstanceRepository;
        this.gameOutcomeService = gameOutcomeService;
        this.gameResultService = gameResultService;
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

    /**
     * Ids of the batch's league-scoped games whose league the viewer can read, using one
     * {@code readableLeagueIds} call. Result rows exist only for such games; every other game is
     * treated as a non-league game so an unreadable league is not revealed through result fields.
     */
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

    @BatchMapping(typeName = "Game", field = "sportAllowsDraws")
    public Map<GameGraphQLDto, Boolean> sportAllowsDraws(List<GameGraphQLDto> games) {
        // No currently-implemented sport allows draws (D4 in PR 7 design). When a draw-capable
        // sport is added, branch on game.getSportType() here.
        Map<GameGraphQLDto, Boolean> out = new HashMap<>();
        for (GameGraphQLDto game : games) {
            out.put(game, false);
        }
        return out;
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

        Map<Long, Optional<Long>> winnersByGameId = gameOutcomeService.getGameWinners(gameIds);

        for (GameGraphQLDto game : games) {
            boolean winnerDerivable =
                    winnersByGameId.getOrDefault(game.getId(), Optional.empty()).isPresent();
            out.put(game, GameOutcomes.derive(game.getGameStatus(), resultsById.get(game.getId()), winnerDerivable));
        }
        return out;
    }

    /**
     * Display-only league role. Null for anonymous viewers, non-league games, games whose league the
     * viewer cannot read, and viewers without a league role. CAPTAIN and PARTICIPANT require an active
     * membership in the game's league; ADMIN comes from league ADMIN or admin of the owning org.
     */
    @BatchMapping(typeName = "Game", field = "viewerLeagueRole")
    public Map<GameGraphQLDto, LeagueGameRole> viewerLeagueRole(
            List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<GameGraphQLDto, LeagueGameRole> out = new HashMap<>();
        for (GameGraphQLDto game : games) {
            out.put(game, null);
        }
        if (principal == null || SecurityConstants.ANONYMOUS_USER_ID.equals(principal.id())) {
            return out;
        }

        LeagueGameContext ctx = loadLeagueGameContext(games);
        Map<Long, League> leaguesById = ctx.leaguesById();
        Set<Long> readableLeagueIds = leagueService.readableLeagueIds(leaguesById.keySet(), principal);
        if (readableLeagueIds.isEmpty()) {
            return out;
        }
        Map<Long, List<Long>> sourceTeamIdsByGameId = ctx.sourceTeamIdsByGameId();

        Set<Long> participantGameIds =
                teamInstanceRepository.findGameIdsWhereUserIsRosterMember(ctx.leagueGameIds(), principal.id());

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
            boolean isOrgAdmin = orgAdminIds.contains(league.getOrganizationId());
            boolean isLeagueAdmin = LeagueRole.ADMIN == leagueRoles.get(league.getId());
            if (isOrgAdmin || isLeagueAdmin) {
                out.put(game, LeagueGameRole.ADMIN);
                continue;
            }
            if (!leagueRoles.containsKey(league.getId())) {
                continue;
            }
            List<Long> sourceTeamIds = sourceTeamIdsByGameId.getOrDefault(game.getId(), List.of());
            if (sourceTeamIds.stream().anyMatch(captainOfLeagueTeamIds::contains)) {
                out.put(game, LeagueGameRole.CAPTAIN);
            } else if (participantGameIds.contains(game.getId())) {
                out.put(game, LeagueGameRole.PARTICIPANT);
            }
        }
        return out;
    }

    @BatchMapping(typeName = "GameViewerCan", field = "reportResult")
    public Map<GameViewerCanGraphQLDto, Boolean> reportResult(
            List<GameViewerCanGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return leagueFlag(sources, principal, LeagueGameCapabilities::reportResult);
    }

    @BatchMapping(typeName = "GameViewerCan", field = "confirmResult")
    public Map<GameViewerCanGraphQLDto, Boolean> confirmResult(
            List<GameViewerCanGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return leagueFlag(sources, principal, LeagueGameCapabilities::confirmResult);
    }

    @BatchMapping(typeName = "GameViewerCan", field = "disputeResult")
    public Map<GameViewerCanGraphQLDto, Boolean> disputeResult(
            List<GameViewerCanGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return leagueFlag(sources, principal, LeagueGameCapabilities::disputeResult);
    }

    @BatchMapping(typeName = "GameViewerCan", field = "voidResult")
    public Map<GameViewerCanGraphQLDto, Boolean> voidResult(
            List<GameViewerCanGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return leagueFlag(sources, principal, LeagueGameCapabilities::voidResult);
    }

    @BatchMapping(typeName = "GameViewerCan", field = "reschedule")
    public Map<GameViewerCanGraphQLDto, Boolean> reschedule(
            List<GameViewerCanGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return leagueFlag(sources, principal, LeagueGameCapabilities::reschedule);
    }

    @BatchMapping(typeName = "GameViewerCan", field = "forfeit")
    public Map<GameViewerCanGraphQLDto, Boolean> forfeit(
            List<GameViewerCanGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return leagueFlag(sources, principal, LeagueGameCapabilities::forfeit);
    }

    /**
     * One league flag for each source. The six flags share one memoised Cerbos batch inside {@code
     * GameResultService.leagueGameCapabilities}; sources without a league, or whose game the viewer cannot read, never reach it. No DataLoader is
     * registered: a loader caches for the whole execution, so a {@code gameEvents} subscription would keep the
     * first push's flags.
     */
    private Map<GameViewerCanGraphQLDto, Boolean> leagueFlag(
            List<GameViewerCanGraphQLDto> sources,
            PlaygroundPrincipal principal,
            Predicate<LeagueGameCapabilities> flag) {
        Set<Long> leagueGameIds = new HashSet<>();
        for (GameViewerCanGraphQLDto source : sources) {
            if (hasLeagueFlags(source)) {
                leagueGameIds.add(source.getGameId());
            }
        }
        Map<Long, LeagueGameCapabilities> capabilities =
                leagueGameIds.isEmpty() ? Map.of() : gameResultService.leagueGameCapabilities(leagueGameIds, principal);
        Map<GameViewerCanGraphQLDto, Boolean> out = new HashMap<>();
        for (GameViewerCanGraphQLDto source : sources) {
            out.put(
                    source,
                    hasLeagueFlags(source)
                            && flag.test(capabilities.getOrDefault(source.getGameId(), LeagueGameCapabilities.NONE)));
        }
        return out;
    }

    /** A league flag needs a league game the viewer can read ({@code game:read} is the core service's verdict). */
    private static boolean hasLeagueFlags(GameViewerCanGraphQLDto source) {
        return source.getLeagueId() != null && source.isReadable();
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

    /**
     * The forfeit winner when the row stores one, otherwise the winner derived from the game's current
     * scores (null on a tie). A {@code GameResult} shares its id with its game, so {@code source.id()} is the
     * game id.
     */
    @BatchMapping(typeName = "GameResult", field = "winnerTeamInstance")
    public Map<GameResultGraphQLDto, TeamInstanceGraphQLDto> winnerTeamInstance(List<GameResultGraphQLDto> sources) {
        Set<Long> scoredGameIds = new HashSet<>();
        for (GameResultGraphQLDto source : sources) {
            if (source.forfeitWinnerTeamInstanceId() == null) {
                scoredGameIds.add(source.id());
            }
        }
        Map<Long, Optional<Long>> derivedWinners =
                scoredGameIds.isEmpty() ? Map.of() : gameOutcomeService.getGameWinners(scoredGameIds);

        Map<GameResultGraphQLDto, Long> winnerIdBySource = new HashMap<>();
        Set<Long> tiIds = new HashSet<>();
        for (GameResultGraphQLDto source : sources) {
            Long winnerId = source.forfeitWinnerTeamInstanceId() != null
                    ? source.forfeitWinnerTeamInstanceId()
                    : derivedWinners.getOrDefault(source.id(), Optional.empty()).orElse(null);
            winnerIdBySource.put(source, winnerId);
            if (winnerId != null) {
                tiIds.add(winnerId);
            }
        }

        Map<Long, TeamInstanceGraphQLDto> byId = new HashMap<>();
        if (!tiIds.isEmpty()) {
            for (TeamInstance ti : teamInstanceRepository.findAllById(tiIds)) {
                byId.put(ti.getId(), conversionService.convert(ti, TeamInstanceGraphQLDto.class));
            }
        }
        Map<GameResultGraphQLDto, TeamInstanceGraphQLDto> out = new HashMap<>();
        for (GameResultGraphQLDto source : sources) {
            Long winnerId = winnerIdBySource.get(source);
            out.put(source, winnerId == null ? null : byId.get(winnerId));
        }
        return out;
    }

    /**
     * Bulk-loaded league context for {@code viewerLeagueRole}. Internal only: {@code leaguesById} is not
     * read-gated, so callers never return its leagues to the client.
     */
    private record LeagueGameContext(
            Set<Long> leagueGameIds, Map<Long, League> leaguesById, Map<Long, List<Long>> sourceTeamIdsByGameId) {}

    /**
     * Two queries: load the Leagues referenced by the batch's league-scoped games (for org ids and
     * Cerbos resources), and the source-team ids per game (via TeamInstance.sourceTeamId, for the
     * captain-derived role).
     */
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

        Map<Long, List<Long>> sourceTeamIdsByGameId = new HashMap<>();
        for (TeamInstance ti : teamInstanceRepository.findByGame_IdIn(leagueGameIds)) {
            if (ti.getSourceTeamId() != null) {
                sourceTeamIdsByGameId
                        .computeIfAbsent(ti.getGame().getId(), _ -> new ArrayList<>())
                        .add(ti.getSourceTeamId());
            }
        }

        return new LeagueGameContext(leagueGameIds, leaguesById, sourceTeamIdsByGameId);
    }
}
