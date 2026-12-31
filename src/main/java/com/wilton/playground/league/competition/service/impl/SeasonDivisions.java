package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.exception.FullException;
import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.league.competition.domain.Division;
import com.wilton.playground.league.competition.repository.DivisionRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class SeasonDivisions {

    static final int MAX_IN_A_SEASON = 20;

    private final DivisionRepository divisionRepository;

    @Autowired
    SeasonDivisions(DivisionRepository divisionRepository) {
        this.divisionRepository = divisionRepository;
    }

    void requireInSeason(Long divisionId, Long seasonId) {
        if (divisionId != null && !divisionRepository.existsByIdAndSeasonId(divisionId, seasonId)) {
            throw new InputNotAcceptedException();
        }
    }

    Map<Long, Long> copy(Long fromSeasonId, Long toSeasonId) {
        Map<Long, Long> copyIdById = new HashMap<>();
        List<Division> missing = new ArrayList<>();
        for (Division division : divisionRepository.findBySeasonIdInOrderByCreatedDateAscIdAsc(Set.of(fromSeasonId))) {
            Optional<Division> sameName = divisionRepository.findByNameInAnyCase(toSeasonId, division.getName());
            if (sameName.isPresent()) {
                copyIdById.put(division.getId(), sameName.get().getId());
            } else {
                missing.add(division);
            }
        }
        if (divisionRepository.countBySeasonId(toSeasonId) + missing.size() > MAX_IN_A_SEASON) {
            throw new FullException();
        }

        Instant createdDate = Instant.now();
        for (Division division : missing) {
            Division copy = new Division();
            copy.setSeasonId(toSeasonId);
            copy.setName(division.getName());
            copyIdById.put(division.getId(), divisionRepository.save(copy).getId());
            createdDate = createdDate.plusMillis(1);
            copy.setCreatedDate(createdDate);
        }
        return copyIdById;
    }
}
