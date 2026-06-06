package com.wilton.playground.league.competition.service.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.FootballFormat;
import com.wilton.playground.core.domain.sport.PickleballFormat;
import com.wilton.playground.core.domain.sport.PickleballScoringType;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.domain.sport.VolleyballFormat;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Sport-format defaults stored on {@code League.gameDefaults} and snapshotted onto every Game
 * scheduled in the league via {@code LeagueScheduleServiceImpl.createScheduledGame}. Six variants,
 * one per sport with {@code *GameMetadata} support; SOFTBALL / SWIM leagues store {@code null}
 * because those sports lack metadata entities and cannot be scheduled via the league API.
 *
 * <p>Mirrors the {@code core.service.dto.sport.*GameMetadataRequest} record shapes — the league-
 * side translator in {@code LeagueScheduleServiceImpl} converts each variant into the matching
 * core request when calling {@code GameService.createGame}.
 *
 * <p>Persisted as JSONB via {@code @JdbcTypeCode(SqlTypes.JSON)}; the discriminator is the
 * {@code "sport"} JSON property. {@code visible = false} means Jackson consumes the property for
 * dispatch and does not pass it to the canonical record constructor — safe because no record
 * variant has a {@code sport} component (the {@code sport()} accessor is computed). Property
 * names within each variant are written to the DB in {@code snake_case} per Spring's
 * {@code spring.jackson.property-naming-strategy: SNAKE_CASE} on the shared ObjectMapper used by
 * the JSONB FormatMapper — raw SQL queries against {@code league.game_defaults} must use
 * snake_case keys.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "sport", visible = false)
@JsonSubTypes({
    @JsonSubTypes.Type(value = LeagueGameDefaults.Basketball.class, name = "BASKETBALL"),
    @JsonSubTypes.Type(value = LeagueGameDefaults.Football.class, name = "FOOTBALL"),
    @JsonSubTypes.Type(value = LeagueGameDefaults.Baseball.class, name = "BASEBALL"),
    @JsonSubTypes.Type(value = LeagueGameDefaults.Tennis.class, name = "TENNIS"),
    @JsonSubTypes.Type(value = LeagueGameDefaults.Volleyball.class, name = "VOLLEYBALL"),
    @JsonSubTypes.Type(value = LeagueGameDefaults.Pickleball.class, name = "PICKLEBALL"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
public sealed interface LeagueGameDefaults {

    /**
     * Sports that have a {@code *GameMetadata} variant and therefore require gameDefaults at
     * league-create time and can be scheduled via the league API. Single source of truth: matches
     * the six record variants below.
     */
    Set<SportType> SCHEDULABLE_SPORTS = Collections.unmodifiableSet(EnumSet.of(
            SportType.BASKETBALL,
            SportType.FOOTBALL,
            SportType.BASEBALL,
            SportType.TENNIS,
            SportType.VOLLEYBALL,
            SportType.PICKLEBALL));

    /** Sports with no metadata variant — gameDefaults must be omitted and scheduling is rejected. */
    Set<SportType> UNSCHEDULABLE_SPORTS = Collections.unmodifiableSet(EnumSet.of(SportType.SOFTBALL, SportType.SWIM));

    SportType sport();

    record Basketball(BasketballFormat format, Integer periods) implements LeagueGameDefaults {
        @Override
        public SportType sport() {
            return SportType.BASKETBALL;
        }
    }

    record Football(FootballFormat format, Integer periods) implements LeagueGameDefaults {
        @Override
        public SportType sport() {
            return SportType.FOOTBALL;
        }
    }

    record Baseball(Integer innings) implements LeagueGameDefaults {
        @Override
        public SportType sport() {
            return SportType.BASEBALL;
        }
    }

    record Tennis(TennisFormat format, Integer bestOf, Boolean tiebreakFinalSet) implements LeagueGameDefaults {
        @Override
        public SportType sport() {
            return SportType.TENNIS;
        }
    }

    record Volleyball(
            VolleyballFormat format, Integer bestOf, Integer pointsPerSet, Integer pointsPerFinalSet, Boolean winByTwo)
            implements LeagueGameDefaults {
        @Override
        public SportType sport() {
            return SportType.VOLLEYBALL;
        }
    }

    record Pickleball(
            PickleballFormat format,
            Integer bestOf,
            Integer pointsPerGame,
            Boolean winByTwo,
            PickleballScoringType scoringType)
            implements LeagueGameDefaults {
        @Override
        public SportType sport() {
            return SportType.PICKLEBALL;
        }
    }
}
