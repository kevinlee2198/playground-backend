package com.wilton.playground.core.security;

import com.wilton.playground.common.security.queryplan.AttributeMapping;
import com.wilton.playground.common.security.queryplan.JpaQueryPlanAdapter;
import com.wilton.playground.common.shared.GameRole;
import com.wilton.playground.core.domain.GameInvitation;
import com.wilton.playground.core.domain.GameInvitationStatus;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.user.domain.PlaygroundUser;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

public final class GameVisibilityAttributeMaps {

    public static final String GAME_RESOURCE_NAME = "game";

    public static final String LINK_ACCESS = "request.resource.attr.link_access";

    private GameVisibilityAttributeMaps() {}

    /**
     * Build a JPA attribute map for Cerbos game-visibility plan filtering.
     *
     * <p>Maps the following Cerbos resource attributes to JPA predicates:
     * <ul>
     *   <li>{@code game_visibility} — path to the {@code visibility} column on the game.</li>
     *   <li>{@code game_owner_id} — subquery on {@code game_member} where role = OWNER.</li>
     *   <li>{@code game_editor_ids} — subquery on {@code game_member} where role = EDITOR.</li>
     *   <li>{@code game_participant_ids} — subqueries checking both team_instance_members (via team_instance)
     *       and individual_participant paths.</li>
     *   <li>{@code game_pending_invitee_ids} — subquery on {@code game_invitation} with PENDING status.</li>
     *   <li>{@code game_accepted_invitee_ids} — subquery on {@code game_invitation} with ACCEPTED status.</li>
     *   <li>{@code game_group_id} — {@code groupId IN (...)} on the game; matches nothing when the list is empty.</li>
     *   <li>{@code game_league_id} — {@code leagueId IN (...)} on the game; matches nothing when the list is empty.</li>
     *   <li>{@code game_origin} — path to the {@code origin} column on the game.</li>
     *   <li>{@code link_access} — {@code id IN (linkGrantedGameIds)} on the game; matches nothing when the set is
     *       empty. Accepts only {@code == true}.</li>
     * </ul>
     *
     * @param gamePathFromRoot function that, given the entity root, returns the JPA path
     *                         to the game entity (e.g., {@code root -> root} for Game queries,
     *                         {@code root -> root.get("game")} for statistic queries)
     * @param linkGrantedGameIds ids of the games this read may open through their link; empty for none
     * @param <T> the root entity type
     * @return immutable attribute map suitable for {@link JpaQueryPlanAdapter#toSpecification}
     */
    public static <T> Map<String, AttributeMapping<T>> forJpa(
            Function<Root<T>, Path<?>> gamePathFromRoot, Set<Long> linkGrantedGameIds) {
        Map<String, AttributeMapping<T>> map = new HashMap<>();

        map.put(
                "request.resource.attr.game_visibility",
                new AttributeMapping.PathMapping<>(
                        root -> gamePathFromRoot.apply(root).get("visibility")));

        map.put(
                "request.resource.attr.game_origin",
                new AttributeMapping.PathMapping<>(
                        root -> gamePathFromRoot.apply(root).get("origin")));

        Set<Long> grant = Set.copyOf(linkGrantedGameIds);
        map.put(LINK_ACCESS, new AttributeMapping.PredicateMapping<>((cb, root, op, val) -> {
            requireEqTrue(op, val);
            return grant.isEmpty()
                    ? cb.disjunction()
                    : gamePathFromRoot.apply(root).get("id").in(grant);
        }));

        map.put("request.resource.attr.game_owner_id", gameMemberByRole(gamePathFromRoot, GameRole.OWNER));
        map.put("request.resource.attr.game_editor_ids", gameMemberByRole(gamePathFromRoot, GameRole.EDITOR));

        map.put(
                "request.resource.attr.game_participant_ids",
                new AttributeMapping.PredicateMapping<>((cb, root, op, val) -> {
                    Path<?> gamePath = gamePathFromRoot.apply(root);

                    Subquery<Long> teamSq = cb.createQuery().subquery(Long.class);
                    var ti = teamSq.from(TeamInstance.class);
                    Join<TeamInstance, PlaygroundUser> rosterJoin = ti.join("roster", JoinType.INNER);
                    teamSq.select(cb.literal(1L));
                    teamSq.where(
                            cb.equal(ti.get("game").get("id"), gamePath.get("id")),
                            cb.equal(rosterJoin.get("id"), val));

                    Subquery<Long> ipSq = cb.createQuery().subquery(Long.class);
                    var ip = ipSq.from(IndividualParticipant.class);
                    ipSq.select(cb.literal(1L));
                    ipSq.where(cb.equal(ip.get("game").get("id"), gamePath.get("id")), cb.equal(ip.get("userId"), val));

                    return cb.or(cb.exists(teamSq), cb.exists(ipSq));
                }));

        map.put(
                "request.resource.attr.game_pending_invitee_ids",
                gameInvitationByStatus(gamePathFromRoot, GameInvitationStatus.PENDING));
        map.put(
                "request.resource.attr.game_accepted_invitee_ids",
                gameInvitationByStatus(gamePathFromRoot, GameInvitationStatus.ACCEPTED));

        map.put("request.resource.attr.game_group_id", new AttributeMapping.PredicateMapping<>((cb, root, op, val) -> {
            List<Long> groupIds = toLongIds(val);
            return groupIds.isEmpty()
                    ? cb.disjunction()
                    : gamePathFromRoot.apply(root).get("groupId").in(groupIds);
        }));

        map.put("request.resource.attr.game_league_id", new AttributeMapping.PredicateMapping<>((cb, root, op, val) -> {
            List<Long> leagueIds = toLongIds(val);
            return leagueIds.isEmpty()
                    ? cb.disjunction()
                    : gamePathFromRoot.apply(root).get("leagueId").in(leagueIds);
        }));

        return Map.copyOf(map);
    }

    public static void requireEqTrue(String operator, Object value) {
        if (!"eq".equals(operator) || !Boolean.TRUE.equals(value)) {
            throw new IllegalArgumentException("link_access supports only == true");
        }
    }

    public static List<Long> toLongIds(Object cerbosValue) {
        if (cerbosValue instanceof Collection<?> values) {
            return values.stream().map(v -> Long.valueOf(v.toString())).toList();
        }
        return List.of(Long.valueOf(cerbosValue.toString()));
    }

    private static <T> AttributeMapping.PredicateMapping<T> gameMemberByRole(
            Function<Root<T>, Path<?>> gamePathFromRoot, GameRole role) {
        return new AttributeMapping.PredicateMapping<>((cb, root, op, val) -> {
            Path<?> gamePath = gamePathFromRoot.apply(root);
            Subquery<Long> sq = cb.createQuery().subquery(Long.class);
            var member = sq.from(GameMember.class);
            sq.select(cb.literal(1L));
            sq.where(
                    cb.equal(member.get("game").get("id"), gamePath.get("id")),
                    cb.equal(member.get("role"), role),
                    cb.equal(member.get("user").get("id"), val));
            return cb.exists(sq);
        });
    }

    private static <T> AttributeMapping.PredicateMapping<T> gameInvitationByStatus(
            Function<Root<T>, Path<?>> gamePathFromRoot, GameInvitationStatus status) {
        return new AttributeMapping.PredicateMapping<>((cb, root, op, val) -> {
            Path<?> gamePath = gamePathFromRoot.apply(root);
            Subquery<Long> sq = cb.createQuery().subquery(Long.class);
            var gi = sq.from(GameInvitation.class);
            sq.select(cb.literal(1L));
            sq.where(
                    cb.equal(gi.get("game").get("id"), gamePath.get("id")),
                    cb.equal(gi.get("status"), status),
                    cb.equal(gi.get("invitee").get("id"), val));
            return cb.exists(sq);
        });
    }
}
