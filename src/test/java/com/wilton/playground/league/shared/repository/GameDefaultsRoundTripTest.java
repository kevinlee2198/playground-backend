package com.wilton.playground.league.shared.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.repository.CommunityRows;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.FootballFormat;
import com.wilton.playground.core.domain.sport.PickleballFormat;
import com.wilton.playground.core.domain.sport.PickleballScoringType;
import com.wilton.playground.core.domain.sport.SoccerFormat;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.domain.sport.VolleyballFormat;
import com.wilton.playground.core.service.dto.sport.BaseballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.FootballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.PickleballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.SoccerGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.TennisGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.VolleyballGameMetadataRequest;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import jakarta.persistence.EntityManager;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class GameDefaultsRoundTripTest extends AbstractDataJpaTest {

    @Autowired
    private LeagueRepository leagueRepository;

    @Autowired
    private GameSeriesRepository gameSeriesRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entityManager;

    private record Stored(GameMetadataRequest defaults, String json) {}

    private static Stored everySetting(SportType sport) {
        return switch (sport) {
            case BASEBALL -> new Stored(new BaseballGameMetadataRequest(9), """
                    {"sport": "BASEBALL", "innings": 9}""");
            case BASKETBALL -> new Stored(new BasketballGameMetadataRequest(BasketballFormat.FIVE_ON_FIVE, 4), """
                    {"sport": "BASKETBALL", "format": "FIVE_ON_FIVE", "periods": 4}""");
            case FOOTBALL -> new Stored(new FootballGameMetadataRequest(FootballFormat.FLAG_FOOTBALL, 2), """
                    {"sport": "FOOTBALL", "format": "FLAG_FOOTBALL", "periods": 2}""");
            case TENNIS -> new Stored(new TennisGameMetadataRequest(TennisFormat.SINGLES, 3, true), """
                    {"sport": "TENNIS", "bestOf": 3, "format": "SINGLES", "tiebreakFinalSet": true}""");
            case PICKLEBALL ->
                new Stored(
                        new PickleballGameMetadataRequest(
                                PickleballFormat.DOUBLES, 3, 11, true, PickleballScoringType.RALLY),
                        """
                    {"sport": "PICKLEBALL", "bestOf": 3, "format": "DOUBLES", "winByTwo": true, \
                    "scoringType": "RALLY", "pointsPerGame": 11}""");
            case VOLLEYBALL ->
                new Stored(new VolleyballGameMetadataRequest(VolleyballFormat.BEACH, 3, 21, 15, true), """
                    {"sport": "VOLLEYBALL", "bestOf": 3, "format": "BEACH", "winByTwo": true, \
                    "pointsPerSet": 21, "pointsPerFinalSet": 15}""");
            case SOCCER -> new Stored(new SoccerGameMetadataRequest(SoccerFormat.SEVEN_ON_SEVEN, 2, 25), """
                    {"sport": "SOCCER", "format": "SEVEN_ON_SEVEN", "periods": 2, "minutesPerPeriod": 25}""");
        };
    }

    @Nested
    class GameDefaultsRoundTrip {

        @ParameterizedTest
        @EnumSource
        void league_keepsTheStoredShape(SportType sport) {
            assertLeagueRoundTrip(sport, everySetting(sport));
        }

        @Test
        void aSettingNobodyChose_isStoredAsNull() {
            assertLeagueRoundTrip(SportType.BASEBALL, new Stored(new BaseballGameMetadataRequest(null), """
                    {"sport": "BASEBALL", "innings": null}"""));
        }

        private void assertLeagueRoundTrip(SportType sport, Stored stored) {
            Long leagueId = saveLeague(sport, stored.defaults());
            entityManager.flush();
            entityManager.clear();

            assertThat(storedText("league", leagueId)).isEqualTo(stored.json());
            assertThat(leagueRepository.findById(leagueId).orElseThrow().getGameDefaults())
                    .isEqualTo(stored.defaults());
        }

        @Test
        void gameSeries_keepsTheStoredShape() {
            Stored stored = everySetting(SportType.BASKETBALL);
            Long creatorId = seedUser("series-creator");
            Long groupId = new CommunityRows(jdbc).group(creatorId, "Series Group");

            GameSeries series = new GameSeries();
            series.setGroupId(groupId);
            series.setName("Tuesday Hoops");
            series.setRequestId(UUID.randomUUID());
            series.setEveryWeeks(1);
            series.setDays(new DayOfWeek[] {DayOfWeek.WEDNESDAY});
            series.setFirstDay(LocalDate.of(2025, 1, 8));
            series.setStartTime(LocalTime.of(10, 0));
            series.setDurationMinutes(90);
            series.setSportType(SportType.BASKETBALL);
            series.setGameDefaults(stored.defaults());
            Long seriesId = gameSeriesRepository.save(series).getId();
            entityManager.flush();
            entityManager.clear();

            assertThat(storedText("game_series", seriesId)).isEqualTo(stored.json());
            assertThat(gameSeriesRepository.findById(seriesId).orElseThrow().getGameDefaults())
                    .isEqualTo(stored.defaults());
        }

        @Test
        void unknownJsonField_isIgnored_forForwardCompatibility() {
            Long leagueId = saveLeague(
                    SportType.BASKETBALL, new BasketballGameMetadataRequest(BasketballFormat.FIVE_ON_FIVE, 4));
            entityManager.flush();
            entityManager.clear();
            jdbc.update(
                    "update league set game_defaults = game_defaults || '{\"future_field\": \"x\"}' where id = ?",
                    leagueId);

            assertThat(leagueRepository.findById(leagueId).orElseThrow().getGameDefaults())
                    .isEqualTo(new BasketballGameMetadataRequest(BasketballFormat.FIVE_ON_FIVE, 4));
        }
    }

    private String storedText(String table, Long id) {
        return (String) entityManager
                .createNativeQuery("SELECT CAST(game_defaults AS text) FROM " + table + " WHERE id = :id")
                .setParameter("id", id)
                .getSingleResult();
    }

    private Long saveLeague(SportType sport, GameMetadataRequest defaults) {
        Long creatorId = seedUser(sport + "-creator");
        Long orgId = new CommunityRows(jdbc).organization(creatorId, "Test Org " + sport);

        League league = new League();
        league.setOrganizationId(orgId);
        league.setName("Test League " + sport);
        league.setSportType(sport);
        league.setVisibility(LeagueVisibility.PUBLIC);
        league.setTimezone("America/New_York");
        league.setCreatedByUserId(creatorId);
        league.setGameDefaults(defaults);
        return leagueRepository.save(league).getId();
    }

    private Long seedUser(String username) {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO playground_user (keycloak_sub, username, display_name, locale) "
                                + "VALUES (:sub, :sub, :sub, 'en-US') RETURNING id")
                        .setParameter("sub", username)
                        .getSingleResult())
                .longValue();
    }
}
