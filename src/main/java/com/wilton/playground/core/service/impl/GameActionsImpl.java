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
        Map<Long, GameState> states = new HashMap<>();
        games.forEach((gameId, game) -> states.put(gameId, stateOf(game, principal.id())));

        Set<GameQuestion> possible = possibleNow(questions, states);
        Set<Long> archivedGameIds = gameWriteGate.readOnlyGameIds(
                gameIdsOf(possible).stream().map(games::get).toList());
        Set<GameQuestion> writable = writable(possible, states, archivedGameIds);
        if (writable.isEmpty()) {
            return answers(questions, Set.of());
        }
        Map<Long, PolicyFacts> facts = policyFactsOf(gameIdsOf(writable), games);
        Set<GameQuestion> permitted = permitted(writable, facts, states, principal);
        return answers(questions, withoutJoinsAcrossABlock(permitted, facts, principal.id()));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void require(
            Set<GameQuestion> anyOf, Game lockedGame, GameParentLock parentLock, PlaygroundPrincipal principal) {
        requireOneOf(anyOf, lockedGame, parentLock.readOnlyGameIds(), principal);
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
        Map<Long, PolicyFacts> facts = policyFactsOf(Set.of(gameId), Map.of(gameId, game));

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

    private GameState stateOf(Game game, Long viewerId) {
        Map<Long, Set<Long>> playersByTeam = new HashMap<>();
        for (TeamRosterRow row : teamInstanceRepository.findRosterRowsByGameId(game.getId())) {
            Set<Long> players = playersByTeam.computeIfAbsent(row.getTeamInstanceId(), _ -> new HashSet<>());
            if (row.getUserId() != null) {
                players.add(row.getUserId());
            }
        }
        return new GameState(
                game.getGameStatus(),
                game.isRecorded(),
                ParticipationRule.of(gameMetadataService.getGameMetadata(game)),
                playersByTeam,
                individualParticipantRepository.findUserIdsByGameId(game.getId()),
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

    private Map<Long, PolicyFacts> policyFactsOf(Set<Long> gameIds, Map<Long, Game> games) {
        Set<Long> gameIdsWithResult = gameResultPresence.gameIdsWithResult(gameIds);
        Map<Long, PolicyFacts> facts = new HashMap<>();
        for (Long gameId : gameIds) {
            Game game = games.get(gameId);
            facts.put(
                    gameId,
                    new PolicyFacts(
                            GameAuthScope.of(game),
                            gameOwnershipResolver.resolve(gameId),
                            gameInviteeResolver.resolve(gameId),
                            gameIdsWithResult.contains(gameId),
                            game.getSportType(),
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
}
