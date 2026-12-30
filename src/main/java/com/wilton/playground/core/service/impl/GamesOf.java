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

final class GamesOf {

    private GamesOf() {}

    static Specification<Game> season(Long seasonId, GamesOfFilter filter) {
        return in("seasonId", seasonId).and(matching(filter));
    }

    static Specification<Game> group(Long groupId, GamesOfFilter filter) {
        return in("groupId", groupId).and(matching(filter));
    }

    private static Specification<Game> in(String parent, Long parentId) {
        return (game, query, cb) -> cb.equal(game.get(parent), parentId);
    }

    private static Specification<Game> matching(GamesOfFilter filter) {
        return (game, query, cb) -> {
            List<Predicate> conditions = new ArrayList<>();
            if (!CollectionUtils.isEmpty(filter.statuses())) {
                conditions.add(game.get("gameStatus").in(filter.statuses()));
            }
            if (filter.startAfter() != null) {
                conditions.add(cb.greaterThanOrEqualTo(game.get("startDate"), filter.startAfter()));
            }
            if (filter.startBefore() != null) {
                conditions.add(cb.lessThanOrEqualTo(game.get("startDate"), filter.startBefore()));
            }
            if (filter.leagueTeamId() != null) {
                Subquery<Long> gamesOfTeam = query.subquery(Long.class);
                Root<GameSide> side = gamesOfTeam.from(GameSide.class);
                gamesOfTeam
                        .select(side.get("game").get("id"))
                        .where(cb.equal(side.get("leagueTeamId"), filter.leagueTeamId()));
                conditions.add(game.get("id").in(gamesOfTeam));
            }
            return cb.and(conditions);
        };
    }
}
