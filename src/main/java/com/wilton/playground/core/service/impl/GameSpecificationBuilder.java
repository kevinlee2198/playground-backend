package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.jpa.domain.Specification;

public class GameSpecificationBuilder {
    public static Specification<Game> withFilter(QueryGameRequest filter) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            // 1. Sport Type Filter
            if (filter.getSportType() != null) {
                predicates.add(cb.equal(root.get("sportType"), filter.getSportType()));
            }

            // 2. Date Range Filter
            if (filter.getStartAfter() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("startDate"), filter.getStartAfter()));
            }
            if (filter.getStartBefore() != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("startDate"), filter.getStartBefore()));
            }
            if (filter.getEndAfter() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("endDate"), filter.getEndAfter()));
            }
            if (filter.getEndBefore() != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("endDate"), filter.getEndBefore()));
            }
            if (filter.getGameStatus() != null) {
                predicates.add(cb.equal(root.get("gameStatus"), filter.getGameStatus()));
            }

            // 3. Player ID Filter - check BOTH paths
            if (filter.getPlayerId() != null) {
                // Path 1: Game -> TeamInstance -> Player
                Join<Game, TeamInstance> teams = root.join("teamInstances", JoinType.LEFT);
                Join<TeamInstance, Player> teamPlayers = teams.join("players", JoinType.LEFT);
                Predicate teamPath = cb.equal(teamPlayers.get("id"), filter.getPlayerId());

                // Path 2: Game -> IndividualParticipant -> Player
                Join<Game, IndividualParticipant> individuals = root.join("individualParticipants", JoinType.LEFT);
                Predicate individualPath = cb.equal(individuals.get("player").get("id"), filter.getPlayerId());

                // Match if player is found in EITHER path
                predicates.add(cb.or(teamPath, individualPath));

                query.distinct(true);
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }
}
