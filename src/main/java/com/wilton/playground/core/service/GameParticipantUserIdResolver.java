package com.wilton.playground.core.service;

import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import java.util.HashSet;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Resolves the set of PlaygroundUser IDs (JWT sub) of all players
 * participating in a game (across all teams or as individuals).
 * Used to populate the game_participant_ids Cerbos resource attribute.
 */
@Service
public class GameParticipantUserIdResolver {

    private final TeamInstanceRepository teamInstanceRepository;
    private final IndividualParticipantRepository individualParticipantRepository;

    @Autowired
    public GameParticipantUserIdResolver(
            TeamInstanceRepository teamInstanceRepository,
            IndividualParticipantRepository individualParticipantRepository) {
        this.teamInstanceRepository = teamInstanceRepository;
        this.individualParticipantRepository = individualParticipantRepository;
    }

    /**
     * Returns the union of all PlaygroundUser IDs of players in the game,
     * regardless of whether the game uses team or individual participation.
     *
     * @param gameId the game to resolve participants for
     * @return set of PlaygroundUser IDs (Keycloak sub claims)
     */
    @Transactional(readOnly = true)
    public Set<String> resolveParticipantUserIds(Long gameId) {
        Set<String> userIds = new HashSet<>();
        userIds.addAll(teamInstanceRepository.findUserIdsByGameId(gameId));
        userIds.addAll(individualParticipantRepository.findUserIdsByGameId(gameId));
        return userIds;
    }
}
