package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAddNotice;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.domain.GameSelfRemoval;
import com.wilton.playground.core.domain.GameTag;
import com.wilton.playground.core.domain.GameUserId;
import com.wilton.playground.core.repository.GameAddNoticeRepository;
import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.GameSelfRemovalRepository;
import com.wilton.playground.core.repository.GameTagRepository;
import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.service.GameParticipantRemovalHook;
import com.wilton.playground.core.service.dto.event.AddedToGameNotificationEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

@Component
class RecordedGamePlayers {

    private final TeamInstanceRepository teamInstanceRepository;
    private final IndividualParticipantRepository individualParticipantRepository;
    private final GameTagRepository gameTagRepository;
    private final GameSelfRemovalRepository gameSelfRemovalRepository;
    private final GameAddNoticeRepository gameAddNoticeRepository;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final GameMemberRepository gameMemberRepository;
    private final List<GameParticipantRemovalHook> removalHooks;

    @Autowired
    RecordedGamePlayers(
            TeamInstanceRepository teamInstanceRepository,
            IndividualParticipantRepository individualParticipantRepository,
            GameTagRepository gameTagRepository,
            GameSelfRemovalRepository gameSelfRemovalRepository,
            GameAddNoticeRepository gameAddNoticeRepository,
            ApplicationEventPublisher applicationEventPublisher,
            GameMemberRepository gameMemberRepository,
            List<GameParticipantRemovalHook> removalHooks) {
        this.teamInstanceRepository = teamInstanceRepository;
        this.individualParticipantRepository = individualParticipantRepository;
        this.gameTagRepository = gameTagRepository;
        this.gameSelfRemovalRepository = gameSelfRemovalRepository;
        this.gameAddNoticeRepository = gameAddNoticeRepository;
        this.applicationEventPublisher = applicationEventPublisher;
        this.gameMemberRepository = gameMemberRepository;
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

    void added(Long gameId, Set<Long> joined, Long actorId) {
        Set<Long> others = new HashSet<>(joined);
        others.remove(actorId);
        if (others.isEmpty()) {
            return;
        }
        gameTagRepository.saveAll(others.stream()
                .map(userId -> new GameTag(gameId, userId, actorId))
                .toList());
        Set<Long> recipients = new TreeSet<>(others);
        recipients.removeAll(gameAddNoticeRepository.findUserIdsInGame(gameId, others));
        if (recipients.isEmpty()) {
            return;
        }
        gameAddNoticeRepository.saveAll(recipients.stream()
                .map(userId -> new GameAddNotice(gameId, userId))
                .toList());
        applicationEventPublisher.publishEvent(
                new AddedToGameNotificationEvent(gameId, actorId, List.copyOf(recipients)));
    }

    Map<Long, List<Long>> selfRemovedVisibleTo(Collection<Long> gameIds, Long viewerId) {
        if (viewerId == null || SecurityConstants.ANONYMOUS_USER_ID.equals(viewerId)) {
            return Map.of();
        }
        Set<Long> organized = new HashSet<>();
        for (GameMember member : gameMemberRepository.findByGame_IdInAndUser_Id(gameIds, viewerId)) {
            organized.add(member.getGame().getId());
        }
        if (organized.isEmpty()) {
            return Map.of();
        }
        Map<Long, List<Long>> userIdsByGameId = new HashMap<>();
        for (GameSelfRemoval removal : gameSelfRemovalRepository.findById_GameIdIn(organized)) {
            userIdsByGameId
                    .computeIfAbsent(removal.getId().getGameId(), gameId -> new ArrayList<>())
                    .add(removal.getId().getUserId());
        }
        userIdsByGameId.values().forEach(Collections::sort);
        return userIdsByGameId;
    }
}
