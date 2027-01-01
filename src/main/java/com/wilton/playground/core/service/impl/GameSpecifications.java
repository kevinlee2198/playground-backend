package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameResult;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.service.dto.GamesOfFilter;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.time.Instant;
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
                conditions.add(playedByOneOf(Set.of(filter.leagueTeamId())).toPredicate(root, query, cb));
            }
            if (Boolean.TRUE.equals(filter.needsResult())) {
                conditions.add(hasBegunWithoutAConfirmedResult(Instant.now()).toPredicate(root, query, cb));
            }
            return cb.and(conditions);
        };
    }

    private static Specification<Game> hasBegunWithoutAConfirmedResult(Instant now) {
        return (root, query, cb) -> {
            Subquery<Long> confirmed = query.subquery(Long.class);
            Root<GameResult> result = confirmed.from(GameResult.class);
            confirmed
                    .select(result.get("id"))
                    .where(cb.equal(result.get("id"), root.get("id")), cb.isNotNull(result.get("confirmedAt")));
            return cb.and(
                    cb.or(
                            root.get("gameStatus").in(GameStatus.IN_PROGRESS, GameStatus.COMPLETE),
                            cb.and(
                                    cb.equal(root.get("gameStatus"), GameStatus.SCHEDULED),
                                    cb.lessThanOrEqualTo(root.get("startDate"), now))),
                    cb.not(cb.exists(confirmed)));
        };
    }

    static Specification<Game> playedByOneOf(Set<Long> leagueTeamIds) {
        return (root, query, cb) -> {
            Subquery<Long> gamesOfTeams = query.subquery(Long.class);
            Root<GameSide> side = gamesOfTeams.from(GameSide.class);
            gamesOfTeams
                    .select(side.get("game").get("id"))
                    .where(side.get("leagueTeamId").in(leagueTeamIds));
            return root.get("id").in(gamesOfTeams);
        };
    }
}
