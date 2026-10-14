package com.wilton.playground.league.shared.service.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.FootballFormat;
import com.wilton.playground.core.domain.sport.PickleballFormat;
import com.wilton.playground.core.domain.sport.PickleballScoringType;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.domain.sport.VolleyballFormat;
import com.wilton.playground.core.service.dto.sport.BaseballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.FootballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.PickleballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.TennisGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.VolleyballGameMetadataRequest;
import com.wilton.playground.league.exception.GameDefaultsRequiredException;
import com.wilton.playground.league.exception.GameDefaultsSportMismatchException;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Sport-format defaults stored on {@code League.gameDefaults} / {@code GameSeries.gameDefaults}
 * and snapshotted onto every Game scheduled in the league (via {@code
 * LeagueScheduleServiceImpl.createScheduledGame}) or materialized from the series. One variant
 * per sport with {@code *GameMetadata} support. {@code createLeague} and {@code createGameSeries}
 * require defaults and {@code GameMetadataInput} has no SOFTBALL / SWIM branch, so those two
 * sports cannot back a league or a series at all.
 *
 * <p>Mirrors the {@code core.service.dto.sport.*GameMetadataRequest} record shapes;
 * {@link #toGameMetadataRequest()} converts each variant for {@code GameService.createGame}.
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
    @JsonSubTypes.Type(value = GameDefaults.Basketball.class, name = "BASKETBALL"),
    @JsonSubTypes.Type(value = GameDefaults.Football.class, name = "FOOTBALL"),
    @JsonSubTypes.Type(value = GameDefaults.Baseball.class, name = "BASEBALL"),
    @JsonSubTypes.Type(value = GameDefaults.Tennis.class, name = "TENNIS"),
    @JsonSubTypes.Type(value = GameDefaults.Volleyball.class, name = "VOLLEYBALL"),
    @JsonSubTypes.Type(value = GameDefaults.Pickleball.class, name = "PICKLEBALL"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
public sealed interface GameDefaults {

    /**
     * Sports that can back a league or series: each has a {@code *GameMetadata} variant and a
     * {@code GameMetadataInput} branch to supply it. Every league and series must provide
     * gameDefaults at create time, so only these six sports are creatable. Single source of truth —
     * matches the six record variants below.
     */
    Set<SportType> SUPPORTED_SPORTS = Collections.unmodifiableSet(EnumSet.of(
            SportType.BASKETBALL,
            SportType.FOOTBALL,
            SportType.BASEBALL,
            SportType.TENNIS,
            SportType.VOLLEYBALL,
            SportType.PICKLEBALL));

    SportType sport();

    /**
     * Enforces the gameDefaults contract shared by leagues and series: defaults are required and
     * their branch must match the target's sport. The schema can't express this cross-field rule,
     * so the services own it.
     */
    static void requireMatching(SportType sport, GameDefaults defaults) {
        if (!SUPPORTED_SPORTS.contains(sport)) {
            // Checked first: with a non-null schema input the null branch below is unreachable,
            // and a SOFTBALL/SWIM request would otherwise read as a sport mismatch.
            throw GameDefaultsRequiredException.unsupportedSport(sport, SUPPORTED_SPORTS);
        }
        if (defaults == null) {
            throw new GameDefaultsRequiredException(sport, SUPPORTED_SPORTS);
        }
        if (defaults.sport() != sport) {
            throw new GameDefaultsSportMismatchException(sport, defaults.sport());
        }
        // GameMetadataInput's format is optional (it doubles as the update input), but every
        // scheduled/materialized game needs one — core's metadata format column is required.
        boolean missingFormat =
                switch (defaults) {
                    case Basketball b -> b.format() == null;
                    case Football f -> f.format() == null;
                    case Baseball _ -> false;
                    case Tennis t -> t.format() == null;
                    case Volleyball v -> v.format() == null;
                    case Pickleball p -> p.format() == null;
                };
        if (missingFormat) {
            throw new IllegalArgumentException("gameDefaults for " + sport + " must specify a format");
        }
    }

    /** The core per-sport metadata request a game created from these defaults is seeded with. */
    default GameMetadataRequest toGameMetadataRequest() {
        return switch (this) {
            case Basketball b -> new BasketballGameMetadataRequest(b.format(), b.periods());
            case Football f -> new FootballGameMetadataRequest(f.format(), f.periods());
            case Baseball b -> new BaseballGameMetadataRequest(b.innings());
            case Tennis t -> new TennisGameMetadataRequest(t.format(), t.bestOf(), t.tiebreakFinalSet());
            case Volleyball v ->
                new VolleyballGameMetadataRequest(
                        v.format(), v.bestOf(), v.pointsPerSet(), v.pointsPerFinalSet(), v.winByTwo());
            case Pickleball p ->
                new PickleballGameMetadataRequest(
                        p.format(), p.bestOf(), p.pointsPerGame(), p.winByTwo(), p.scoringType());
        };
    }

    /**
     * Whether games created from these defaults take individual participants or teams — mirrors
     * the {@code *GameMetadata.getParticipationType()} core derives from the same format.
     */
    default ParticipationType participationType() {
        return switch (this) {
            case Basketball b -> b.format().getParticipationType();
            case Football f -> f.format().getParticipationType();
            case Baseball _ -> ParticipationType.TEAM;
            case Tennis t -> t.format().getParticipationType();
            case Volleyball v -> v.format().getParticipationType();
            case Pickleball p -> p.format().getParticipationType();
        };
    }

    record Basketball(BasketballFormat format, Integer periods) implements GameDefaults {
        @Override
        public SportType sport() {
            return SportType.BASKETBALL;
        }
    }

    record Football(FootballFormat format, Integer periods) implements GameDefaults {
        @Override
        public SportType sport() {
            return SportType.FOOTBALL;
        }
    }

    record Baseball(Integer innings) implements GameDefaults {
        @Override
        public SportType sport() {
            return SportType.BASEBALL;
        }
    }

    record Tennis(TennisFormat format, Integer bestOf, Boolean tiebreakFinalSet) implements GameDefaults {
        @Override
        public SportType sport() {
            return SportType.TENNIS;
        }
    }

    record Volleyball(
            VolleyballFormat format, Integer bestOf, Integer pointsPerSet, Integer pointsPerFinalSet, Boolean winByTwo)
            implements GameDefaults {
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
            implements GameDefaults {
        @Override
        public SportType sport() {
            return SportType.PICKLEBALL;
        }
    }
}
