package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.league.competition.domain.LeaguePlayer;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.domain.PlayerStatus;
import com.wilton.playground.user.domain.PlaygroundUser;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.util.Locale;
import java.util.Set;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.query.EscapeCharacter;

final class MemberSpecifications {

    private MemberSpecifications() {}

    static Specification<Membership> activeWithPersonIn(Long communityId) {
        return (root, query, cb) -> {
            root.fetch("person");
            return cb.and(cb.equal(root.get("communityId"), communityId), cb.isNull(root.get("endedAt")));
        };
    }

    static Specification<Membership> shownAs(String nameContains, Set<Long> hiddenUserIds) {
        String pattern = "%" + EscapeCharacter.DEFAULT.escape(nameContains.toLowerCase(Locale.ROOT)) + "%";
        return (root, query, cb) -> {
            Path<Object> person = root.get("person");
            Subquery<Long> accounts = query.subquery(Long.class);
            Root<PlaygroundUser> account = accounts.from(PlaygroundUser.class);
            accounts.select(account.get("id"))
                    .where(
                            cb.equal(account.get("id"), person.get("userId")),
                            contains(cb, account.get("displayName"), pattern));
            Predicate byAccount = hiddenUserIds.isEmpty()
                    ? cb.exists(accounts)
                    : cb.and(cb.not(person.get("userId").in(hiddenUserIds)), cb.exists(accounts));
            return cb.or(byAccount, cb.and(cb.isNull(person.get("userId")), contains(cb, person.get("name"), pattern)));
        };
    }

    static Specification<Membership> withoutTeamIn(Long seasonId, Long leagueId) {
        return (root, query, cb) -> {
            Path<Long> userId = root.get("person").get("userId");
            Subquery<Long> places = query.subquery(Long.class);
            Root<LeagueTeamRoster> place = places.from(LeagueTeamRoster.class);
            Root<LeaguePlayer> player = places.from(LeaguePlayer.class);
            Root<LeagueTeam> team = places.from(LeagueTeam.class);
            Root<Season> season = places.from(Season.class);
            places.select(player.get("userId"))
                    .where(
                            cb.equal(place.get("playerId"), player.get("id")),
                            cb.equal(place.get("teamId"), team.get("id")),
                            cb.isNull(place.get("removedAt")),
                            cb.isNotNull(player.get("userId")),
                            cb.notEqual(player.get("status"), PlayerStatus.REMOVED),
                            cb.isNull(team.get("archivedAt")),
                            cb.equal(team.get("seasonId"), season.get("id")),
                            cb.equal(season.get("id"), seasonId),
                            cb.equal(season.get("leagueId"), leagueId));
            return cb.or(cb.isNull(userId), cb.not(userId.in(places)));
        };
    }

    private static Predicate contains(CriteriaBuilder cb, Expression<String> name, String pattern) {
        return cb.like(cb.lower(name), pattern, EscapeCharacter.DEFAULT.getEscapeCharacter());
    }
}
