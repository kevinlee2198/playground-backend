package com.wilton.playground.core.service;

import com.wilton.playground.core.repository.CommunityGamesRow;
import com.wilton.playground.core.repository.GameAthleteRepository;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CommunityGameCounts {

    private final GameAthleteRepository gameAthleteRepository;

    @Autowired
    public CommunityGameCounts(GameAthleteRepository gameAthleteRepository) {
        this.gameAthleteRepository = gameAthleteRepository;
    }

    /** How many games of that league or group each person is on, in one query. Who is on none is left out. */
    @Transactional(readOnly = true)
    public Map<PersonInCommunity, Integer> count(Collection<PersonInCommunity> persons) {
        Map<PersonInCommunity, Integer> counts = new HashMap<>();
        if (persons.isEmpty()) {
            return counts;
        }
        for (CommunityGamesRow row : gameAthleteRepository.countGamesInCommunities(
                persons.stream().map(PersonInCommunity::personId).collect(Collectors.toSet()),
                persons.stream().map(PersonInCommunity::communityId).collect(Collectors.toSet()))) {
            counts.put(new PersonInCommunity(row.getPersonId(), row.getCommunityId()), Math.toIntExact(row.getGames()));
        }
        return counts;
    }

    public record PersonInCommunity(Long personId, Long communityId) {}
}
