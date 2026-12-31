package com.wilton.playground.core.service.impl;

import static com.wilton.playground.core.security.GameVisibilityAttributeMaps.GAME_RESOURCE_NAME;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.queryplan.SqlAttributeMapping;
import com.wilton.playground.common.security.queryplan.SqlFragment;
import com.wilton.playground.common.security.queryplan.SqlQueryPlanAdapter;
import com.wilton.playground.common.security.queryplan.SqlQueryPlanResult;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.core.domain.GameAudience;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.security.GameVisibilityAttributeMaps;
import dev.cerbos.sdk.PlanResourcesResult;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class GameAccessSql {

    static final Map<String, SqlAttributeMapping> ATTRIBUTES = attributes(false);

    static final Map<String, SqlAttributeMapping> ATTRIBUTES_WITH_EVERY_LINK = attributes(true);

    private static Map<String, SqlAttributeMapping> attributes(boolean withEveryLink) {
        Map<String, SqlAttributeMapping> map = new HashMap<>();

        map.put("request.resource.attr.game_visibility", new SqlAttributeMapping.ColumnMapping(GameAudience.SQL));
        map.put("request.resource.attr.game_origin", new SqlAttributeMapping.ColumnMapping("g.origin"));
        SqlFragment linkAccess = new SqlFragment(withEveryLink ? "TRUE" : "FALSE", Map.of());
        map.put(
                GameVisibilityAttributeMaps.LINK_ACCESS,
                new SqlAttributeMapping.SqlFragmentMapping((op, val, prefix) -> {
                    GameVisibilityAttributeMaps.requireEqTrue(op, val);
                    return linkAccess;
                }));

        map.put(
                "request.resource.attr.game_owner_id",
                new SqlAttributeMapping.SqlFragmentMapping((op, val, prefix) -> new SqlFragment(
                        "EXISTS (SELECT 1 FROM game_member gm WHERE gm.game_id = g.id"
                                + " AND gm.role = 'OWNER' AND gm.user_id = :" + prefix + ")",
                        Map.of(prefix, SqlFragment.toLong(val)))));

        map.put(
                "request.resource.attr.game_editor_ids",
                new SqlAttributeMapping.SqlFragmentMapping((op, val, prefix) -> new SqlFragment(
                        "EXISTS (SELECT 1 FROM game_member gm WHERE gm.game_id = g.id"
                                + " AND gm.role = 'EDITOR' AND gm.user_id = :" + prefix + ")",
                        Map.of(prefix, SqlFragment.toLong(val)))));

        map.put(
                "request.resource.attr.game_participant_ids",
                new SqlAttributeMapping.SqlFragmentMapping((op, val, prefix) ->
                        new SqlFragment(GameQueryBuilder.playedBy(prefix), Map.of(prefix, SqlFragment.toLong(val)))));

        map.put(
                "request.resource.attr.game_place_user_ids",
                new SqlAttributeMapping.SqlFragmentMapping((op, val, prefix) ->
                        new SqlFragment(GameQueryBuilder.hasAPlace(prefix), Map.of(prefix, SqlFragment.toLong(val)))));

        map.put(
                "request.resource.attr.game_pending_invitee_ids",
                new SqlAttributeMapping.SqlFragmentMapping((op, val, prefix) -> new SqlFragment(
                        "EXISTS (SELECT 1 FROM game_invitation gi WHERE gi.game_id = g.id"
                                + " AND gi.status = 'PENDING' AND gi.invitee_id = :" + prefix + ")",
                        Map.of(prefix, SqlFragment.toLong(val)))));

        map.put(
                "request.resource.attr.game_accepted_invitee_ids",
                new SqlAttributeMapping.SqlFragmentMapping((op, val, prefix) -> new SqlFragment(
                        "EXISTS (SELECT 1 FROM game_invitation gi WHERE gi.game_id = g.id"
                                + " AND gi.status = 'ACCEPTED' AND gi.invitee_id = :" + prefix + ")",
                        Map.of(prefix, SqlFragment.toLong(val)))));

        map.put("request.resource.attr.game_group_id", new SqlAttributeMapping.SqlFragmentMapping((op, val, prefix) -> {
            List<Long> groupIds = GameVisibilityAttributeMaps.toLongIds(val);
            return groupIds.isEmpty()
                    ? new SqlFragment("FALSE", Map.of())
                    : new SqlFragment("g.group_id IN (:" + prefix + ")", Map.of(prefix, groupIds));
        }));

        map.put(
                "request.resource.attr.game_league_id",
                new SqlAttributeMapping.SqlFragmentMapping((op, val, prefix) -> {
                    List<Long> leagueIds = GameVisibilityAttributeMaps.toLongIds(val);
                    return leagueIds.isEmpty()
                            ? new SqlFragment("FALSE", Map.of())
                            : new SqlFragment(
                                    "g.season_id IN (SELECT s.id FROM season s WHERE s.league_id IN (:" + prefix + "))",
                                    Map.of(prefix, leagueIds));
                }));

        return Map.copyOf(map);
    }

    private final PermissionService permissionService;
    private final GamePermissionPrincipals gamePermissionPrincipals;
    private final EntityManager entityManager;

    @Autowired
    GameAccessSql(
            PermissionService permissionService,
            GamePermissionPrincipals gamePermissionPrincipals,
            EntityManager entityManager) {
        this.permissionService = permissionService;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
        this.entityManager = entityManager;
    }

    SqlQueryPlanResult readableBy(PlaygroundPrincipal principal) {
        return allowed(principal, "read", ATTRIBUTES);
    }

    SqlFragment readableOutsideBlocksBy(PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
        SqlFragment readable = readableBy(principal).condition();
        SqlFragment outsideBlocks = GameQueryBuilder.outsideBlocks(
                principal == null ? null : principal.id(),
                BlockedUserContext.orEmpty(blockedUserContext).getBlockedUserIds());
        Map<String, Object> parameters = new HashMap<>(readable.parameters());
        parameters.putAll(outsideBlocks.parameters());
        return new SqlFragment(readable.sql() + " AND " + outsideBlocks.sql(), parameters);
    }

    SqlQueryPlanResult readableWithEveryLinkBy(PlaygroundPrincipal principal) {
        return allowed(principal, "read", ATTRIBUTES_WITH_EVERY_LINK);
    }

    SqlQueryPlanResult wholePlaceReadableBy(PlaygroundPrincipal principal) {
        return allowed(principal, "read_whole_place", ATTRIBUTES);
    }

    Set<Long> findWholePlaceReadable(Set<Long> gameIds, PlaygroundPrincipal principal) {
        return findAllowed(gameIds, wholePlaceReadableBy(principal).condition());
    }

    Set<Long> findAnswersReadable(Set<Long> gameIds, PlaygroundPrincipal principal) {
        return findAllowed(
                gameIds, allowed(principal, "read_answers", ATTRIBUTES).condition());
    }

    private Set<Long> findAllowed(Set<Long> gameIds, SqlFragment allowed) {
        Query query = entityManager
                .createNativeQuery("SELECT g.id FROM game g WHERE g.id IN (:gameIds) AND " + allowed.sql(), Long.class)
                .setParameter("gameIds", gameIds);
        allowed.parameters().forEach(query::setParameter);
        List<?> ids = query.getResultList();
        return ids.stream().map(Long.class::cast).collect(Collectors.toSet());
    }

    private SqlQueryPlanResult allowed(
            PlaygroundPrincipal principal, String action, Map<String, SqlAttributeMapping> attributes) {
        PlanResourcesResult plan =
                permissionService.planResources(gamePermissionPrincipals.build(principal), GAME_RESOURCE_NAME, action);
        return SqlQueryPlanAdapter.toSql(plan, attributes, action);
    }
}
