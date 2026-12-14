package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.GuestParticipant;
import com.wilton.playground.core.domain.GuestSource;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GuestParticipantRepository extends JpaRepository<GuestParticipant, Long> {

    String OWNED_GUESTS_HEAD = """
            SELECT p.id AS "id", p.display_name AS "displayName", p.added_by_user_id AS "addedByUserId",
                   p.sort_name AS "sortName", c.game_count AS "gameCount"
            FROM (
                SELECT g.id, g.display_name, g.added_by_user_id, lower(g.display_name) AS sort_name
                FROM guest_participant g
                CROSS JOIN LATERAL (
                    SELECT 1 FROM team_instance_guests tig WHERE tig.guest_participant_id = g.id
                    UNION ALL
                    SELECT 1 FROM individual_participant ip WHERE ip.guest_participant_id = g.id
                    LIMIT 1
                ) on_a_game
                WHERE g.added_by_user_id = :ownerId
                  AND g.source = 'ORGANIZER'
                  AND starts_with(lower(g.display_name), lower(:search))
            """;

    String OWNED_GUESTS_AFTER_CURSOR = """
                  AND (lower(g.display_name), g.id) > (:afterName, :afterId)
            """;

    String OWNED_GUESTS_TAIL = """
                ORDER BY lower(g.display_name), g.id
                LIMIT :limit
            ) p
            CROSS JOIN LATERAL (
                SELECT count(DISTINCT x.game_id) AS game_count
                FROM (
                    SELECT ti.game_id
                    FROM team_instance_guests tig
                    JOIN team_instance ti ON ti.id = tig.team_instance_id
                    WHERE tig.guest_participant_id = p.id
                    UNION ALL
                    SELECT ip.game_id
                    FROM individual_participant ip
                    WHERE ip.guest_participant_id = p.id
                ) x
            ) c
            ORDER BY p.sort_name, p.id
            """;

    String OWNED_GUESTS_FIRST_PAGE = OWNED_GUESTS_HEAD + OWNED_GUESTS_TAIL;

    String OWNED_GUESTS_NEXT_PAGE = OWNED_GUESTS_HEAD + OWNED_GUESTS_AFTER_CURSOR + OWNED_GUESTS_TAIL;

    @Query(value = OWNED_GUESTS_FIRST_PAGE, nativeQuery = true)
    List<OwnedGuestRow> findOwnedGuests(
            @Param("ownerId") Long ownerId, @Param("search") String search, @Param("limit") int limit);

    @Query(value = OWNED_GUESTS_NEXT_PAGE, nativeQuery = true)
    List<OwnedGuestRow> findOwnedGuestsAfter(
            @Param("ownerId") Long ownerId,
            @Param("search") String search,
            @Param("afterName") String afterName,
            @Param("afterId") Long afterId,
            @Param("limit") int limit);

    List<GuestParticipant> findByIdInAndAddedByUserIdAndSource(
            Collection<Long> ids, Long addedByUserId, GuestSource source);
}
