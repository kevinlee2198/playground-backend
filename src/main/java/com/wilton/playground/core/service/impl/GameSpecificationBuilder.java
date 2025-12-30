package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.domain.Game;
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

            // 3. Player ID Filter (The Complex Join)
            if (filter.getPlayerId() != null) {
                // Join Game -> TeamInstance
                Join<Game, TeamInstance> teams = root.join("teamInstances", JoinType.INNER);
                // Join TeamInstance -> Player (assuming relationship name is 'players')
                Join<TeamInstance, Player> players = teams.join("players", JoinType.INNER);

                predicates.add(cb.equal(players.get("id"), filter.getPlayerId()));

                // CRITICAL: Distinct is required because joining on a one-to-many
                // produces duplicate Game rows for every matching player/team.
                query.distinct(true);
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }
}
