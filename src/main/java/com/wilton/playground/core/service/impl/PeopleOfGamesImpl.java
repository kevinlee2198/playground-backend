package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.domain.GameAnswer;
import com.wilton.playground.core.repository.AthletePlaceRow;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameParentRow;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameGroupMembers;
import com.wilton.playground.core.service.PeopleOfGames;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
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

    @Autowired
    PeopleOfGamesImpl(
            GameRepository gameRepository,
            GameAthleteRepository gameAthleteRepository,
            StandingInvitations standingInvitations,
            GameGroupMembers gameGroupMembers) {
        this.gameRepository = gameRepository;
        this.gameAthleteRepository = gameAthleteRepository;
        this.standingInvitations = standingInvitations;
        this.gameGroupMembers = gameGroupMembers;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<Long>> gameIdsByAccount(Collection<Long> gameIds, Collection<Long> gameIdsWithAnotherStart) {
        Map<Long, Set<Long>> gameIdsByAccount = new HashMap<>();
        List<GameParentRow> ofGroups = gameRepository.findParentsByIdIn(gameIds).stream()
                .filter(game -> game.getGroupId() != null)
                .toList();
        Map<Long, Set<Long>> members = gameGroupMembers.accountIdsByGroupId(
                ofGroups.stream().map(GameParentRow::getGroupId).collect(Collectors.toSet()));
        for (GameParentRow game : ofGroups) {
            members.getOrDefault(game.getGroupId(), Set.of())
                    .forEach(member -> gameIdsOf(member, gameIdsByAccount).add(game.getId()));
        }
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

    private static Set<Long> gameIdsOf(Long accountId, Map<Long, Set<Long>> gameIdsByAccount) {
        return gameIdsByAccount.computeIfAbsent(accountId, _ -> new TreeSet<>());
    }
}
