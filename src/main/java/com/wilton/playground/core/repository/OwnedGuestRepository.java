package com.wilton.playground.core.repository;

import com.wilton.playground.user.domain.Person;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface OwnedGuestRepository extends Repository<Person, Long> {

    String OWNED_GUESTS_HEAD = """
            SELECT p.id AS "id", p.name AS "displayName", p.added_by_user_id AS "addedByUserId",
                   p.sort_name AS "sortName", c.game_count AS "gameCount"
            FROM (
                SELECT g.id, g.name, g.added_by_user_id, lower(g.name) AS sort_name
                FROM person g
                CROSS JOIN LATERAL (
                    SELECT 1 FROM team_instance_guests tig WHERE tig.guest_id = g.id LIMIT 1
                ) on_a_game
                WHERE g.added_by_user_id = :ownerId
                  AND g.source = 'ORGANIZER'
                  AND starts_with(lower(g.name), lower(:search))
            """;

    String OWNED_GUESTS_AFTER_CURSOR = """
                  AND (lower(g.name), g.id) > (:afterName, :afterId)
            """;

    String OWNED_GUESTS_TAIL = """
                ORDER BY lower(g.name), g.id
                LIMIT :limit
            ) p
            CROSS JOIN LATERAL (
                SELECT count(DISTINCT gs.game_id) AS game_count
                FROM team_instance_guests tig
                JOIN game_side gs ON gs.id = tig.team_instance_id
                WHERE tig.guest_id = p.id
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
}
