package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameSelfRemoval;
import com.wilton.playground.core.domain.GameUserId;
import com.wilton.playground.core.repository.GameSelfRemovalRepository;
import com.wilton.playground.core.repository.GameTagRepository;
import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.service.GameParticipantRemovalHook;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class RecordedGamePlayers {

    private final TeamInstanceRepository teamInstanceRepository;
    private final IndividualParticipantRepository individualParticipantRepository;
    private final GameTagRepository gameTagRepository;
    private final GameSelfRemovalRepository gameSelfRemovalRepository;
    private final List<GameParticipantRemovalHook> removalHooks;

    @Autowired
    RecordedGamePlayers(
            TeamInstanceRepository teamInstanceRepository,
            IndividualParticipantRepository individualParticipantRepository,
            GameTagRepository gameTagRepository,
            GameSelfRemovalRepository gameSelfRemovalRepository,
            List<GameParticipantRemovalHook> removalHooks) {
        this.teamInstanceRepository = teamInstanceRepository;
        this.individualParticipantRepository = individualParticipantRepository;
        this.gameTagRepository = gameTagRepository;
        this.gameSelfRemovalRepository = gameSelfRemovalRepository;
        this.removalHooks = removalHooks;
    }

    Set<Long> accountsOn(Long gameId) {
        Set<Long> accounts = new HashSet<>(teamInstanceRepository.findUserIdsByGameId(gameId));
        accounts.addAll(individualParticipantRepository.findUserIdsByGameId(gameId));
        return accounts;
    }

    void left(Game game, Set<Long> userIds, Long actorId) {
        if (userIds.isEmpty()) {
            return;
        }
        for (GameParticipantRemovalHook hook : removalHooks) {
            hook.onAccountsRemoved(game.getId(), game.getSportType(), userIds);
        }
        gameTagRepository.deleteForGameAndUsers(game.getId(), userIds);
        if (userIds.contains(actorId) && !gameSelfRemovalRepository.existsById(new GameUserId(game.getId(), actorId))) {
            gameSelfRemovalRepository.save(new GameSelfRemoval(game.getId(), actorId));
        }
    }

    void rejoined(Long gameId, Long userId) {
        gameSelfRemovalRepository.deleteForGameAndUser(gameId, userId);
    }

    Set<Long> selfRemoved(Long gameId, Set<Long> userIds) {
        if (userIds.isEmpty()) {
            return Set.of();
        }
        return gameSelfRemovalRepository.findUserIdsInGame(gameId, userIds);
    }
}
