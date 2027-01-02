package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAnswer;
import com.wilton.playground.core.domain.GameResult;
import com.wilton.playground.core.repository.AthletePlaceRow;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameResultRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.repository.SideIdRow;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;
import com.wilton.playground.core.service.LockedGame;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameActionsImpl implements GameActions {

    private static final String GAME_STATES_ATTRIBUTE = "core.gameStates";
    private static final String POLICY_FACTS_ATTRIBUTE = "core.gamePolicyFacts";

    private final GameRepository gameRepository;
    private final GameSideRepository gameSideRepository;
    private final GameAthleteRepository gameAthleteRepository;
    private final GameSides gameSides;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameResultRepository gameResultRepository;
    private final GameWriteGate gameWriteGate;
    private final GamePermissionPrincipals gamePermissionPrincipals;
    private final PermissionService permissionService;
    private final SelfJoinAcrossABlock selfJoinAcrossABlock;
    private final GameChanges gameChanges;

    @Autowired
    GameActionsImpl(
            GameRepository gameRepository,
            GameSideRepository gameSideRepository,
            GameAthleteRepository gameAthleteRepository,
            GameSides gameSides,
            GameOwnershipResolver gameOwnershipResolver,
            GameResultRepository gameResultRepository,
            GameWriteGate gameWriteGate,
            GamePermissionPrincipals gamePermissionPrincipals,
            PermissionService permissionService,
            SelfJoinAcrossABlock selfJoinAcrossABlock,
            GameChanges gameChanges) {
        this.gameRepository = gameRepository;
        this.gameSideRepository = gameSideRepository;
        this.gameAthleteRepository = gameAthleteRepository;
        this.gameSides = gameSides;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameResultRepository = gameResultRepository;
        this.gameWriteGate = gameWriteGate;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
        this.permissionService = permissionService;
        this.selfJoinAcrossABlock = selfJoinAcrossABlock;
        this.gameChanges = gameChanges;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<GameQuestion, Boolean> can(Set<GameQuestion> questions, PlaygroundPrincipal principal) {
        Map<Long, Game> games = gameRepository.findAllById(gameIdsOf(questions)).stream()
                .collect(Collectors.toMap(Game::getId, Function.identity()));
        FactsByGame<GameState> knownStates = known(GAME_STATES_ATTRIBUTE, principal);
        Map<Long, GameState> states =
                knownStates.of(games.values(), missing -> statesOf(missing, SecurityUtil.signedInId(principal)));

        Set<GameQuestion> possible = possibleNow(questions, states);
        Set<Long> archivedGameIds = gameWriteGate.readOnlyGameIds(
                gameIdsOf(possible).stream().map(games::get).toList());
        Set<GameQuestion> writable = writable(possible, states, archivedGameIds);
        if (writable.isEmpty()) {
            return answers(questions, Set.of());
        }
        FactsByGame<PolicyFacts> knownFacts = known(POLICY_FACTS_ATTRIBUTE, principal);
        Map<Long, PolicyFacts> facts = knownFacts.of(
                gameIdsOf(writable).stream().map(games::get).toList(),
                missing -> policyFactsOf(missing, Game::getShareToken));
        Set<GameQuestion> permitted = permitted(writable, facts, states, principal);
        return answers(questions, withoutWhatABlockStops(permitted, facts, states, principal));
    }

    private static <T> FactsByGame<T> known(String attribute, PlaygroundPrincipal principal) {
        return principal == null ? new FactsByGame<>() : principal.getAttribute(attribute, FactsByGame::new);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void require(Set<GameQuestion> anyOf, LockedGame lockedGame, PlaygroundPrincipal principal) {
        requireOneOf(anyOf, lockedGame.game(), lockedGame.parentLock().readOnlyGameIds(), principal, null);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean requirePermissionAndAskIfPossible(
            GameQuestion question, LockedGame lockedGame, PlaygroundPrincipal principal) {
        return !possibleAmongThePermitted(
                        Set.of(question),
                        permitted -> !permitted.isEmpty(),
                        lockedGame.game(),
                        lockedGame.parentLock().readOnlyGameIds(),
                        principal,
                        null)
                .isEmpty();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void requireWithLink(
            Set<GameQuestion> anyOf, LockedGame lockedGame, String token, PlaygroundPrincipal principal) {
        requireOneOf(anyOf, lockedGame.game(), lockedGame.parentLock().readOnlyGameIds(), principal, token);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void requireEach(
            Set<GameQuestion> questions, Game game, GameParentLock parentLock, PlaygroundPrincipal principal) {
        requireEnough(
                questions,
                allowed -> allowed.containsAll(questions),
                game,
                parentLock.readOnlyGameIds(),
                principal,
                null);
    }

    @Override
    @Transactional(readOnly = true)
    public void require(GameQuestion question, Game game, PlaygroundPrincipal principal) {
        if (GameWriteGate.isRefusedWhenArchived(GameRules.ruleFor(question).write(), game.getGameStatus())) {
            throw new IllegalArgumentException("An archive refuses this action, so it needs the parent lock");
        }
        requireOneOf(Set.of(question), game, Set.of(), principal, null);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void requireReporterBeforeTheLock(Long gameId, PlaygroundPrincipal principal) {
        Long leagueId = gameRepository.findLeagueIdById(gameId).orElseThrow(GameNotFoundException::new);
        PermissionActionsOnResource report =
                GameRules.reportBeforeTheLock(gameId, leagueId, gameSideRepository.findLeagueTeamIdsByGameId(gameId));
        Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> answers = permissionService.hasPermission(
                gamePermissionPrincipals.buildWithLeagueTeams(principal), List.of(report));
        if (!isPermitted(report, answers)) {
            throw new AccessDeniedException("The caller may not report the result of the game");
        }
    }

    private void requireOneOf(
            Set<GameQuestion> anyOf,
            Game game,
            Set<Long> archivedGameIds,
            PlaygroundPrincipal principal,
            String token) {
        requireEnough(anyOf, allowed -> !allowed.isEmpty(), game, archivedGameIds, principal, token);
    }

    private void requireEnough(
            Set<GameQuestion> questions,
            Predicate<Set<GameQuestion>> isEnough,
            Game game,
            Set<Long> archivedGameIds,
            PlaygroundPrincipal principal,
            String token) {
        if (!isEnough.test(possibleAmongThePermitted(questions, isEnough, game, archivedGameIds, principal, token))) {
            throw new WrongStateException();
        }
    }

    private Set<GameQuestion> possibleAmongThePermitted(
            Set<GameQuestion> questions,
            Predicate<Set<GameQuestion>> isEnough,
            Game game,
            Set<Long> archivedGameIds,
            PlaygroundPrincipal principal,
            String token) {
        Map<Long, GameState> states = statesOf(List.of(game), principal.id());
        Map<Long, PolicyFacts> facts = policyFactsOf(List.of(game), _ -> token);

        Set<GameQuestion> permitted = permitted(questions, facts, states, principal);
        if (!isEnough.test(permitted)) {
            throw new AccessDeniedException("The caller may not do this on the game");
        }
        Set<GameQuestion> writable = writable(permitted, states, archivedGameIds);
        if (!isEnough.test(writable)) {
            throw new GameReadOnlyException();
        }
        return withoutWhatABlockStops(possibleNow(writable, states), facts, states, principal);
    }

    private static Map<GameQuestion, Boolean> answers(Set<GameQuestion> questions, Set<GameQuestion> allowed) {
        return questions.stream().collect(Collectors.toMap(Function.identity(), allowed::contains));
    }

    private Map<Long, GameState> statesOf(List<Game> games, Long viewerId) {
        Set<Long> gameIds = games.stream().map(Game::getId).collect(Collectors.toSet());
        Map<Long, List<SideIdRow>> sides = gameSideRepository.findIdRowsByGameIdIn(gameIds).stream()
                .collect(Collectors.groupingBy(SideIdRow::gameId));
        Map<Long, List<AthletePlaceRow>> athletes = gameAthleteRepository.findPlaceRowsByGameIdIn(gameIds).stream()
                .collect(Collectors.groupingBy(AthletePlaceRow::gameId));
        Map<Long, GameResult> results = gameResultRepository.findAllByIdIn(gameIds).stream()
                .collect(Collectors.toMap(GameResult::getId, Function.identity()));
        Instant now = Instant.now();
        return games.stream()
                .collect(Collectors.toMap(
                        Game::getId,
                        game -> stateOf(
                                game,
                                sides.getOrDefault(game.getId(), List.of()),
                                athletes.getOrDefault(game.getId(), List.of()),
                                results.getOrDefault(game.getId(), new GameResult(game.getId())),
                                viewerId,
                                now)));
    }

    private GameState stateOf(
            Game game,
            List<SideIdRow> sides,
            List<AthletePlaceRow> athletes,
            GameResult result,
            Long viewerId,
            Instant now) {
        long playing = athletes.stream().filter(AthletePlaceRow::plays).count();
        long waiting = athletes.stream()
                .filter(athlete -> athlete.answer() == GameAnswer.WAITING)
                .count();
        return new GameState(
                game.getGameStatus(),
                game.isRecorded(),
                game.getSourceSeriesId() != null,
                game.getLeagueId() != null,
                game.isClosedByItsLeague(),
                ComingGames.hasBegun(game, now),
                game.getStartDate().isAfter(now),
                OpenPlaces.isOpen(game, now),
                gameSides.ruleOf(game),
                Attendance.of(game, now, playing, waiting),
                sides.stream().map(SideIdRow::sideId).collect(Collectors.toSet()),
                sides.stream()
                        .filter(side -> side.leagueTeamId() != null)
                        .collect(Collectors.toMap(SideIdRow::sideId, SideIdRow::leagueTeamId)),
                athletes,
                result,
                viewerId);
    }

    private static Set<GameQuestion> possibleNow(Set<GameQuestion> questions, Map<Long, GameState> states) {
        return questions.stream()
                .filter(question -> states.containsKey(question.gameId()))
                .filter(question ->
                        GameRules.ruleFor(question).possibleNow().test(question, states.get(question.gameId())))
                .collect(Collectors.toSet());
    }

    private static Set<GameQuestion> writable(
            Set<GameQuestion> questions, Map<Long, GameState> states, Set<Long> archivedGameIds) {
        return questions.stream()
                .filter(question -> !archivedGameIds.contains(question.gameId())
                        || !GameWriteGate.isRefusedWhenArchived(
                                GameRules.ruleFor(question).write(),
                                states.get(question.gameId()).status()))
                .collect(Collectors.toSet());
    }

    private Set<GameQuestion> permitted(
            Set<GameQuestion> questions,
            Map<Long, PolicyFacts> facts,
            Map<Long, GameState> states,
            PlaygroundPrincipal principal) {
        Map<GameQuestion, List<PermissionActionsOnResource>> requests = new HashMap<>();
        for (GameQuestion question : questions) {
            Long gameId = question.gameId();
            requests.put(question, GameRules.policiesFor(question, facts.get(gameId), states.get(gameId)));
        }
        boolean asksAboutALeagueTeam = questions.stream()
                .anyMatch(question -> GameRules.asksAboutALeagueTeam(question, states.get(question.gameId())));
        Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> answers = permissionService.hasPermission(
                asksAboutALeagueTeam
                        ? gamePermissionPrincipals.buildWithLeagueTeams(principal)
                        : gamePermissionPrincipals.build(principal),
                requests.values().stream().flatMap(List::stream).toList());
        return questions.stream()
                .filter(question -> requests.get(question).stream().allMatch(request -> isPermitted(request, answers)))
                .collect(Collectors.toSet());
    }

    private Set<GameQuestion> withoutWhatABlockStops(
            Set<GameQuestion> questions,
            Map<Long, PolicyFacts> facts,
            Map<Long, GameState> states,
            PlaygroundPrincipal principal) {
        Set<GameQuestion> stoppable = questions.stream()
                .filter(question -> GameRules.isStoppedByABlock(question, states.get(question.gameId())))
                .collect(Collectors.toSet());
        Set<Long> gameIdsWithABlock = gameIdsOf(stoppable).stream()
                .filter(gameId -> selfJoinAcrossABlock.stops(
                        facts.get(gameId).scope(), facts.get(gameId).ownership(), principal))
                .collect(Collectors.toSet());
        return questions.stream()
                .filter(question -> !(stoppable.contains(question) && gameIdsWithABlock.contains(question.gameId())))
                .collect(Collectors.toSet());
    }

    private Map<Long, PolicyFacts> policyFactsOf(List<Game> games, Function<Game, String> callersToken) {
        Set<Long> addedGameIds =
                games.stream().filter(Game::isLoggedInASeason).map(Game::getId).collect(Collectors.toSet());
        Set<Long> countedGameIds = gameChanges.gameIdsThatEverCounted(addedGameIds);
        Map<Long, PolicyFacts> facts = new HashMap<>();
        for (Game game : games) {
            Long gameId = game.getId();
            facts.put(
                    gameId,
                    new PolicyFacts(
                            GameAuthScope.of(game, callersToken.apply(game)),
                            gameOwnershipResolver.resolve(gameId),
                            game.getStatEntryMode(),
                            addedGameIds.contains(gameId) && !countedGameIds.contains(gameId)));
        }
        return facts;
    }

    private static boolean isPermitted(
            PermissionActionsOnResource request,
            Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> answers) {
        Map<PlaygroundResourceAction, Boolean> answer = answers.getOrDefault(request.getResource(), Map.of());
        return request.getResourceActions().stream().allMatch(action -> answer.getOrDefault(action, false));
    }

    private static Set<Long> gameIdsOf(Collection<GameQuestion> questions) {
        return questions.stream().map(GameQuestion::gameId).collect(Collectors.toSet());
    }

    private record GameVersion(Long gameId, long revision) {
        static GameVersion of(Game game) {
            return new GameVersion(game.getId(), game.getRevision());
        }
    }

    private static class FactsByGame<T> {
        private final Map<GameVersion, T> loaded = new HashMap<>();

        synchronized Map<Long, T> of(Collection<Game> games, Function<List<Game>, Map<Long, T>> load) {
            List<Game> missing = games.stream()
                    .filter(game -> !loaded.containsKey(GameVersion.of(game)))
                    .toList();
            if (!missing.isEmpty()) {
                Map<Long, T> facts = load.apply(missing);
                missing.forEach(game -> loaded.put(GameVersion.of(game), facts.get(game.getId())));
            }
            return games.stream().collect(Collectors.toMap(Game::getId, game -> loaded.get(GameVersion.of(game))));
        }
    }
}
