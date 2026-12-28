package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.repository.TeamRosterRow;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameInviteeResolver;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameResultPresence;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;
import com.wilton.playground.core.service.LockedGame;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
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
    private final TeamInstanceRepository teamInstanceRepository;
    private final IndividualParticipantRepository individualParticipantRepository;
    private final GameMetadataService gameMetadataService;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameInviteeResolver gameInviteeResolver;
    private final GameResultPresence gameResultPresence;
    private final GameWriteGate gameWriteGate;
    private final GamePermissionPrincipals gamePermissionPrincipals;
    private final PermissionService permissionService;
    private final SelfJoinAcrossABlock selfJoinAcrossABlock;

    @Autowired
    GameActionsImpl(
            GameRepository gameRepository,
            TeamInstanceRepository teamInstanceRepository,
            IndividualParticipantRepository individualParticipantRepository,
            GameMetadataService gameMetadataService,
            GameOwnershipResolver gameOwnershipResolver,
            GameInviteeResolver gameInviteeResolver,
            GameResultPresence gameResultPresence,
            GameWriteGate gameWriteGate,
            GamePermissionPrincipals gamePermissionPrincipals,
            PermissionService permissionService,
            SelfJoinAcrossABlock selfJoinAcrossABlock) {
        this.gameRepository = gameRepository;
        this.teamInstanceRepository = teamInstanceRepository;
        this.individualParticipantRepository = individualParticipantRepository;
        this.gameMetadataService = gameMetadataService;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameInviteeResolver = gameInviteeResolver;
        this.gameResultPresence = gameResultPresence;
        this.gameWriteGate = gameWriteGate;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
        this.permissionService = permissionService;
        this.selfJoinAcrossABlock = selfJoinAcrossABlock;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<GameQuestion, Boolean> can(Set<GameQuestion> questions, PlaygroundPrincipal principal) {
        Map<Long, Game> games = gameRepository.findAllById(gameIdsOf(questions)).stream()
                .collect(Collectors.toMap(Game::getId, Function.identity()));
        FactsByGame<GameState> knownStates = principal.getAttribute(GAME_STATES_ATTRIBUTE, FactsByGame::new);
        Map<Long, GameState> states = knownStates.of(games.values(), missing -> statesOf(missing, principal.id()));

        Set<GameQuestion> possible = possibleNow(questions, states);
        Set<Long> archivedGameIds = gameWriteGate.readOnlyGameIds(
                gameIdsOf(possible).stream().map(games::get).toList());
        Set<GameQuestion> writable = writable(possible, states, archivedGameIds);
        if (writable.isEmpty()) {
            return answers(questions, Set.of());
        }
        FactsByGame<PolicyFacts> knownFacts = principal.getAttribute(POLICY_FACTS_ATTRIBUTE, FactsByGame::new);
        Map<Long, PolicyFacts> facts =
                knownFacts.of(gameIdsOf(writable).stream().map(games::get).toList(), this::policyFactsOf);
        Set<GameQuestion> permitted = permitted(writable, facts, states, principal);
        return answers(questions, withoutJoinsAcrossABlock(permitted, facts, principal.id()));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void require(Set<GameQuestion> anyOf, LockedGame lockedGame, PlaygroundPrincipal principal) {
        requireOneOf(anyOf, lockedGame.game(), lockedGame.parentLock().readOnlyGameIds(), principal);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void require(Set<GameQuestion> anyOf, Game game, GameParentLock parentLock, PlaygroundPrincipal principal) {
        requireOneOf(anyOf, game, parentLock.readOnlyGameIds(), principal);
    }

    @Override
    @Transactional(readOnly = true)
    public void require(GameQuestion question, Game game, PlaygroundPrincipal principal) {
        if (GameWriteGate.isRefusedWhenArchived(GameRules.ruleFor(question).write(), game.getGameStatus())) {
            throw new IllegalArgumentException("An archive refuses this action, so it needs the parent lock");
        }
        requireOneOf(Set.of(question), game, Set.of(), principal);
    }

    private void requireOneOf(
            Set<GameQuestion> anyOf, Game game, Set<Long> archivedGameIds, PlaygroundPrincipal principal) {
        Long gameId = game.getId();
        Map<Long, GameState> states = Map.of(gameId, stateOf(game, principal.id()));
        Map<Long, PolicyFacts> facts = policyFactsOf(List.of(game));

        Set<GameQuestion> permitted = permitted(anyOf, facts, states, principal);
        if (permitted.isEmpty()) {
            throw new AccessDeniedException("The caller may not do this on the game");
        }
        Set<GameQuestion> writable = writable(permitted, states, archivedGameIds);
        if (writable.isEmpty()) {
            throw new GameReadOnlyException();
        }
        Set<GameQuestion> possible = possibleNow(writable, states);
        if (withoutJoinsAcrossABlock(possible, facts, principal.id()).isEmpty()) {
            throw new WrongStateException();
        }
    }

    private static Map<GameQuestion, Boolean> answers(Set<GameQuestion> questions, Set<GameQuestion> allowed) {
        return questions.stream().collect(Collectors.toMap(Function.identity(), allowed::contains));
    }

    private Map<Long, GameState> statesOf(List<Game> games, Long viewerId) {
        return games.stream().collect(Collectors.toMap(Game::getId, game -> stateOf(game, viewerId)));
    }

    private GameState stateOf(Game game, Long viewerId) {
        Map<Long, Set<Long>> playersByTeam = new HashMap<>();
        for (TeamRosterRow row : teamInstanceRepository.findRosterRowsByGameId(game.getId())) {
            Set<Long> players = playersByTeam.computeIfAbsent(row.getTeamInstanceId(), _ -> new HashSet<>());
            if (row.getUserId() != null) {
                players.add(row.getUserId());
            }
        }
        ParticipationRule rule = ParticipationRule.of(gameMetadataService.getGameMetadata(game));
        return new GameState(
                game.getGameStatus(),
                game.isRecorded(),
                rule,
                playersByTeam,
                individualParticipantRepository.findUserIdsByGameId(game.getId()),
                rule.type() == ParticipationType.INDIVIDUAL
                        ? individualParticipantRepository.countByGame_Id(game.getId())
                        : 0,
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
        Map<GameQuestion, PermissionActionsOnResource> requests = new HashMap<>();
        for (GameQuestion question : questions) {
            Long gameId = question.gameId();
            requests.put(
                    question, GameRules.ruleFor(question).policy().of(question, facts.get(gameId), states.get(gameId)));
        }
        Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> answers = permissionService.hasPermission(
                gamePermissionPrincipals.build(principal), List.copyOf(requests.values()));
        return questions.stream()
                .filter(question -> isPermitted(requests.get(question), answers))
                .collect(Collectors.toSet());
    }

    private Set<GameQuestion> withoutJoinsAcrossABlock(
            Set<GameQuestion> questions, Map<Long, PolicyFacts> facts, Long viewerId) {
        Set<Long> gameIdsWithABlock = questions.stream()
                .filter(GameActionsImpl::isJoin)
                .map(GameQuestion::gameId)
                .distinct()
                .filter(gameId -> selfJoinAcrossABlock.stops(
                        facts.get(gameId).scope(), facts.get(gameId).ownership(), viewerId))
                .collect(Collectors.toSet());
        return questions.stream()
                .filter(question -> !(isJoin(question) && gameIdsWithABlock.contains(question.gameId())))
                .collect(Collectors.toSet());
    }

    private Map<Long, PolicyFacts> policyFactsOf(List<Game> games) {
        Set<Long> gameIdsWithResult = gameResultPresence.gameIdsWithResult(
                games.stream().map(Game::getId).collect(Collectors.toSet()));
        Map<Long, PolicyFacts> facts = new HashMap<>();
        for (Game game : games) {
            Long gameId = game.getId();
            facts.put(
                    gameId,
                    new PolicyFacts(
                            GameAuthScope.of(game),
                            gameOwnershipResolver.resolve(gameId),
                            gameInviteeResolver.resolve(gameId),
                            gameIdsWithResult.contains(gameId),
                            game.getStatEntryMode()));
        }
        return facts;
    }

    private static boolean isPermitted(
            PermissionActionsOnResource request,
            Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> answers) {
        Map<PlaygroundResourceAction, Boolean> answer = answers.getOrDefault(request.getResource(), Map.of());
        return request.getResourceActions().stream().allMatch(action -> answer.getOrDefault(action, false));
    }

    private static boolean isJoin(GameQuestion question) {
        return question.action() == Action.JOIN;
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
