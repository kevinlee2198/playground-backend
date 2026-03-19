package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.core.GameInvitationStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameInvitation;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Subquery;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.jpa.domain.Specification;

public final class GameSpecificationBuilder {

    private GameSpecificationBuilder() {}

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
            if (filter.getGameStatus() != null) {
                predicates.add(cb.equal(root.get("gameStatus"), filter.getGameStatus()));
            }

            // 3. Organized By Me Filter
            if (Boolean.TRUE.equals(filter.getOrganizedByMe()) && filter.getViewerUserId() != null) {
                Join<Game, GameMember> memberJoin = root.join("gameMembers", JoinType.INNER);
                predicates.add(cb.equal(memberJoin.get("user").get("id"), filter.getViewerUserId()));
                query.distinct(true);
            }

            // 4. Player ID Filter - check BOTH paths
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

            // 5. Invited To Me Filter - PENDING invitations only
            if (Boolean.TRUE.equals(filter.getInvitedToMe()) && filter.getViewerUserId() != null) {
                Subquery<Long> invitedSq = query.subquery(Long.class);
                var gi = invitedSq.from(GameInvitation.class);
                invitedSq.select(cb.literal(1L));
                invitedSq.where(
                        cb.equal(gi.get("game").get("id"), root.get("id")),
                        cb.equal(gi.get("invitee").get("id"), filter.getViewerUserId()),
                        cb.equal(gi.get("status"), GameInvitationStatus.PENDING));
                predicates.add(cb.exists(invitedSq));
            }

            // 6. My Games Filter - participant OR manager OR invited (PENDING/ACCEPTED)
            if (Boolean.TRUE.equals(filter.getMyGames()) && filter.getViewerUserId() != null) {
                String viewerUserId = filter.getViewerUserId();

                // Subquery A: Viewer is a team player (via player.user_id)
                Subquery<Long> teamPlayerSq = query.subquery(Long.class);
                var ti = teamPlayerSq.from(TeamInstance.class);
                Join<TeamInstance, Player> tp = ti.join("players", JoinType.INNER);
                teamPlayerSq.select(cb.literal(1L));
                teamPlayerSq.where(
                        cb.equal(ti.get("game").get("id"), root.get("id")),
                        cb.equal(tp.get("playgroundUser").get("id"), viewerUserId));

                // Subquery B: Viewer is an individual participant (via player.user_id)
                Subquery<Long> individualSq = query.subquery(Long.class);
                var ip = individualSq.from(IndividualParticipant.class);
                individualSq.select(cb.literal(1L));
                individualSq.where(
                        cb.equal(ip.get("game").get("id"), root.get("id")),
                        cb.equal(ip.get("player").get("playgroundUser").get("id"), viewerUserId));

                // Subquery C: Viewer is a game member (owner or editor)
                Subquery<Long> memberSq = query.subquery(Long.class);
                var gm = memberSq.from(GameMember.class);
                memberSq.select(cb.literal(1L));
                memberSq.where(
                        cb.equal(gm.get("game").get("id"), root.get("id")),
                        cb.equal(gm.get("user").get("id"), viewerUserId));

                // Subquery D: Viewer has a PENDING or ACCEPTED invitation
                Subquery<Long> invitationSq = query.subquery(Long.class);
                var giMy = invitationSq.from(GameInvitation.class);
                invitationSq.select(cb.literal(1L));
                invitationSq.where(
                        cb.equal(giMy.get("game").get("id"), root.get("id")),
                        cb.equal(giMy.get("invitee").get("id"), viewerUserId),
                        giMy.get("status").in(GameInvitationStatus.PENDING, GameInvitationStatus.ACCEPTED));

                predicates.add(cb.or(
                        cb.exists(teamPlayerSq),
                        cb.exists(individualSq),
                        cb.exists(memberSq),
                        cb.exists(invitationSq)));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }
}
