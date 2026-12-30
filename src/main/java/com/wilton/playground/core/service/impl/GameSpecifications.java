package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.service.dto.GamesOfFilter;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.util.CollectionUtils;

final class GameSpecifications {

    private GameSpecifications() {}

    static Specification<Game> ofSeason(Long seasonId, GamesOfFilter filter) {
        return of("seasonId", seasonId).and(matching(filter));
    }

    static Specification<Game> ofGroup(Long groupId, GamesOfFilter filter) {
        return of("groupId", groupId).and(matching(filter));
    }

    private static Specification<Game> of(String parent, Long parentId) {
        return (root, query, cb) -> cb.equal(root.get(parent), parentId);
    }

    private static Specification<Game> matching(GamesOfFilter filter) {
        return (root, query, cb) -> {
            List<Predicate> conditions = new ArrayList<>();
            if (!CollectionUtils.isEmpty(filter.statuses())) {
                conditions.add(root.get("gameStatus").in(filter.statuses()));
            }
            if (filter.startAfter() != null) {
                conditions.add(cb.greaterThanOrEqualTo(root.get("startDate"), filter.startAfter()));
            }
            if (filter.startBefore() != null) {
                conditions.add(cb.lessThanOrEqualTo(root.get("startDate"), filter.startBefore()));
            }
            if (filter.leagueTeamId() != null) {
                Subquery<Long> gamesOfTeam = query.subquery(Long.class);
                Root<GameSide> side = gamesOfTeam.from(GameSide.class);
                gamesOfTeam
                        .select(side.get("game").get("id"))
                        .where(cb.equal(side.get("leagueTeamId"), filter.leagueTeamId()));
                conditions.add(root.get("id").in(gamesOfTeam));
            }
            return cb.and(conditions);
        };
    }
}
