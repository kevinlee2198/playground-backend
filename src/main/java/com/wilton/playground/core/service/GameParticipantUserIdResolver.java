package com.wilton.playground.core.service;

import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import java.util.HashSet;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    @Transactional(readOnly = true)
    public Set<Long> resolveParticipantUserIds(Long gameId) {
        Set<Long> userIds = new HashSet<>();
        userIds.addAll(teamInstanceRepository.findUserIdsByGameId(gameId));
        userIds.addAll(individualParticipantRepository.findUserIdsByGameId(gameId));
        return userIds;
    }
}
