package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.domain.geo.PlaceDetails;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.queryplan.SqlFragment;
import com.wilton.playground.core.service.GamePlaces;
import com.wilton.playground.core.service.Venues;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.locationtech.jts.geom.Point;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
class KnownPlaces {

    private static final String TYPED = """
            (SELECT array_agg('% ' || word || '%' ORDER BY length(word) DESC) AS beginnings
             FROM string_to_table(search_text(:text), ' ') AS word WHERE word <> '') typed
            """;

    private static final String USED_BEFORE_QUERY =
            """
            SELECT (array_agg(g.id ORDER BY PLAYED_AT DESC, g.id DESC))[1] AS latest
            FROM game_member gm
            JOIN game g ON g.id = gm.game_id
            LEFT JOIN venue v ON v.id = g.venue_id
            CROSS JOIN TYPED
            WHERE gm.user_id = :viewerUserId AND gm.role = 'OWNER'
              AND ' ' || search_text(concat_ws(' ', COALESCE(v.name, g.place_name), COALESCE(v.street, g.place_street),
                                               COALESCE(v.city, g.place_city))) LIKE ALL (typed.beginnings)
            GROUP BY g.venue_id, g.place_name, g.place_street, g.place_city, g.place_state, g.place_postal_code,
                     g.place_country, g.place_geo
            ORDER BY max(PLAYED_AT) DESC, latest DESC
            LIMIT 3
            """.replace("PLAYED_AT", GameQueryBuilder.PLAYED_AT).replace("TYPED", TYPED);

    private final EntityManager entityManager;
    private final GamePlaces gamePlaces;
    private final Venues venues;
    private final GameAccessSql gameAccessSql;

    @Autowired
    KnownPlaces(EntityManager entityManager, GamePlaces gamePlaces, Venues venues, GameAccessSql gameAccessSql) {
        this.entityManager = entityManager;
        this.gamePlaces = gamePlaces;
        this.venues = venues;
        this.gameAccessSql = gameAccessSql;
    }

    @Transactional(readOnly = true)
    public List<PlaceDetails> usedBefore(String text, PlaygroundPrincipal viewer) {
        List<Long> gameIds = idsOf(USED_BEFORE_QUERY, Map.of("text", text, "viewerUserId", viewer.id()));
        Map<Long, PlaceDetails> places = gamePlaces.placesOf(gameIds, viewer);
        return gameIds.stream().map(places::get).map(PlaceDetails::withoutCourt).toList();
    }

    @Transactional(readOnly = true)
    public List<PlaceDetails> venues(
            String text, Point near, PlaygroundPrincipal viewer, BlockedUserContext blockedUserContext) {
        SqlFragment readable = gameAccessSql.readableBy(viewer).condition();
        SqlFragment outsideBlocks = GameQueryBuilder.outsideBlocks(
                viewer == null ? null : viewer.id(),
                BlockedUserContext.orEmpty(blockedUserContext).getBlockedUserIds());
        Map<String, Object> parameters = new HashMap<>(readable.parameters());
        parameters.putAll(outsideBlocks.parameters());
        parameters.put("text", text);
        String rank = "v.name";
        if (near != null) {
            rank = "v.geo <-> ST_MakePoint(:lng, :lat)::geography";
            parameters.put("lng", near.getX());
            parameters.put("lat", near.getY());
        }
        String sql = """
                SELECT named.id
                FROM (SELECT v.id, %s AS rank
                      FROM %s
                      CROSS JOIN venue v
                      WHERE v.search_name LIKE typed.beginnings[1] AND v.search_name LIKE ALL (typed.beginnings)
                      ORDER BY rank, v.id) named
                WHERE EXISTS (SELECT 1 FROM game g WHERE g.venue_id = named.id AND %s AND %s)
                ORDER BY named.rank, named.id
                LIMIT 5
                """.formatted(rank, TYPED, readable.sql(), outsideBlocks.sql());
        List<Place> found = idsOf(sql, parameters).stream().map(Place::atVenue).toList();
        Map<Place, PlaceDetails> details = venues.detailsOf(found);
        return found.stream().map(details::get).toList();
    }

    private List<Long> idsOf(String sql, Map<String, Object> parameters) {
        Query query = entityManager.createNativeQuery(sql, Long.class);
        parameters.forEach(query::setParameter);
        List<?> ids = query.getResultList();
        return ids.stream().map(Long.class::cast).toList();
    }
}
