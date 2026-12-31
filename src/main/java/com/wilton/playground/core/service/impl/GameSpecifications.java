package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.service.dto.GamesOfFilter;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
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
                conditions.add(playedByOneOf(Set.of(filter.leagueTeamId()), root, query));
            }
            return cb.and(conditions);
        };
    }

    static Specification<Game> playedByOneOf(Set<Long> leagueTeamIds) {
        return (root, query, cb) -> playedByOneOf(leagueTeamIds, root, query);
    }

    private static Predicate playedByOneOf(Set<Long> leagueTeamIds, Root<Game> game, CriteriaQuery<?> query) {
        Subquery<Long> gamesOfTeams = query.subquery(Long.class);
        Root<GameSide> side = gamesOfTeams.from(GameSide.class);
        gamesOfTeams
                .select(side.get("game").get("id"))
                .where(side.get("leagueTeamId").in(leagueTeamIds));
        return game.get("id").in(gamesOfTeams);
    }
}
