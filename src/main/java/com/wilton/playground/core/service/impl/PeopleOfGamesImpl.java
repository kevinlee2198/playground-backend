package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAnswer;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.repository.AthletePlaceRow;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameParentRow;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameGroupMembers;
import com.wilton.playground.core.service.GameLeagueTeams;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import com.wilton.playground.core.service.GameParentAdmins;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.PeopleOfGames;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class PeopleOfGamesImpl implements PeopleOfGames {

    private final GameRepository gameRepository;
    private final GameAthleteRepository gameAthleteRepository;
    private final StandingInvitations standingInvitations;
    private final GameGroupMembers gameGroupMembers;
    private final GameService gameService;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameParentAdmins gameParentAdmins;
    private final GameLeagueTeams gameLeagueTeams;
    private final GameActions gameActions;

    @Autowired
    PeopleOfGamesImpl(
            GameRepository gameRepository,
            GameAthleteRepository gameAthleteRepository,
            StandingInvitations standingInvitations,
            GameGroupMembers gameGroupMembers,
            GameService gameService,
            GameOwnershipResolver gameOwnershipResolver,
            GameParentAdmins gameParentAdmins,
            GameLeagueTeams gameLeagueTeams,
            GameActions gameActions) {
        this.gameRepository = gameRepository;
        this.gameAthleteRepository = gameAthleteRepository;
        this.standingInvitations = standingInvitations;
        this.gameGroupMembers = gameGroupMembers;
        this.gameService = gameService;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameParentAdmins = gameParentAdmins;
        this.gameLeagueTeams = gameLeagueTeams;
        this.gameActions = gameActions;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<Long>> gameIdsByAccount(Collection<Long> gameIds, Collection<Long> gameIdsWithAnotherStart) {
        Map<Long, Set<Long>> gameIdsByAccount = new HashMap<>();
        groupMembersByGameId(gameIds)
                .forEach((gameId, members) -> members.forEach(
                        member -> gameIdsOf(member, gameIdsByAccount).add(gameId)));
        standingInvitations
                .inviteeIdsByGameId(gameIds)
                .forEach((gameId, invitees) -> invitees.forEach(
                        invitee -> gameIdsOf(invitee, gameIdsByAccount).add(gameId)));
        for (AthletePlaceRow place : gameAthleteRepository.findPlaceRowsByGameIdIn(gameIds)) {
            if (place.userId() == null) {
                continue;
            }
            Set<Long> ofAccount = gameIdsOf(place.userId(), gameIdsByAccount);
            if (place.answer() == GameAnswer.OUT && !gameIdsWithAnotherStart.contains(place.gameId())) {
                ofAccount.remove(place.gameId());
            } else {
                ofAccount.add(place.gameId());
            }
        }
        return gameIdsByAccount.entrySet().stream()
                .filter(account -> !account.getValue().isEmpty())
                .collect(Collectors.toMap(Map.Entry::getKey, account -> List.copyOf(account.getValue())));
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> accountsWithoutAnAnswer(Long gameId) {
        List<Long> gameIds = List.of(gameId);
        Set<Long> accounts = new HashSet<>(groupMembersByGameId(gameIds).getOrDefault(gameId, Set.of()));
        for (AthletePlaceRow place : gameAthleteRepository.findPlaceRowsByGameIdIn(gameIds)) {
            if (place.userId() == null) {
                continue;
            }
            if (place.answer() == null) {
                accounts.add(place.userId());
            } else {
                accounts.remove(place.userId());
            }
        }
        accounts.removeAll(standingInvitations.inviteeIdsByGameId(gameIds).getOrDefault(gameId, Set.of()));
        return accounts;
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> accountsWaiting(Long gameId) {
        return gameAthleteRepository.findPlaceRowsByGameIdIn(List.of(gameId)).stream()
                .filter(place -> place.answer() == GameAnswer.WAITING && place.userId() != null)
                .map(AthletePlaceRow::userId)
                .collect(Collectors.toSet());
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> accountsToTellOfALateDropOut(Long gameId, Long athleteUserId) {
        Game game = gameRepository.findById(gameId).orElse(null);
        if (game == null) {
            return Set.of();
        }
        return game.getLeagueId() == null ? organizersOf(game) : captainsOfTheSideOf(athleteUserId, gameId);
    }

    private Set<Long> organizersOf(Game game) {
        GameOwnership ownership = gameOwnershipResolver.resolve(game.getId());
        Set<Long> candidates = new HashSet<>(ownership.editorIds());
        if (ownership.ownerId() != null) {
            candidates.add(ownership.ownerId());
        }
        candidates.addAll(gameParentAdmins.adminIds(null, game.getGroupId()));
        GameQuestion mayChangeIt = GameQuestion.ofGame(game.getId(), GameAction.UPDATE);
        return candidates.stream()
                .filter(accountId -> gameActions
                        .can(Set.of(mayChangeIt), SecurityUtil.principalOfAccount(accountId))
                        .get(mayChangeIt))
                .collect(Collectors.toSet());
    }

    private Set<Long> captainsOfTheSideOf(Long athleteUserId, Long gameId) {
        GameSide side = gameAthleteRepository
                .findByGame_IdAndPerson_UserId(gameId, athleteUserId)
                .map(GameAthlete::getSide)
                .orElse(null);
        if (side == null || side.getLeagueTeamId() == null) {
            return Set.of();
        }
        return gameAthleteRepository.findPlaceRowsByGameIdIn(List.of(gameId)).stream()
                .filter(place -> place.userId() != null && side.getId().equals(place.sideId()))
                .map(AthletePlaceRow::userId)
                .filter(accountId -> gameLeagueTeams
                        .captainOfLeagueTeamIds(SecurityUtil.principalOfAccount(accountId))
                        .contains(side.getLeagueTeamId()))
                .collect(Collectors.toSet());
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<Long>> withGamesTheyMaySee(Map<Long, List<Long>> gameIdsByAccount) {
        Map<Long, Game> games = gameRepository
                .findAllById(
                        gameIdsByAccount.values().stream().flatMap(List::stream).collect(Collectors.toSet()))
                .stream()
                .collect(Collectors.toMap(Game::getId, Function.identity()));
        Map<Long, List<Long>> visible = new HashMap<>();
        gameIdsByAccount.forEach((accountId, gameIds) -> {
            PlaygroundPrincipal account = SecurityUtil.principalOfAccount(accountId);
            List<Long> theirs = gameIds.stream()
                    .filter(gameId -> games.containsKey(gameId) && gameService.isReadable(games.get(gameId), account))
                    .toList();
            if (!theirs.isEmpty()) {
                visible.put(accountId, theirs);
            }
        });
        return visible;
    }

    private Map<Long, Set<Long>> groupMembersByGameId(Collection<Long> gameIds) {
        List<GameParentRow> ofGroups = gameRepository.findParentsByIdIn(gameIds).stream()
                .filter(game -> game.getGroupId() != null)
                .toList();
        Map<Long, Set<Long>> members = gameGroupMembers.accountIdsByGroupId(
                ofGroups.stream().map(GameParentRow::getGroupId).collect(Collectors.toSet()));
        return ofGroups.stream()
                .collect(Collectors.toMap(
                        GameParentRow::getId, game -> members.getOrDefault(game.getGroupId(), Set.of())));
    }

    private static Set<Long> gameIdsOf(Long accountId, Map<Long, Set<Long>> gameIdsByAccount) {
        return gameIdsByAccount.computeIfAbsent(accountId, _ -> new TreeSet<>());
    }
}
