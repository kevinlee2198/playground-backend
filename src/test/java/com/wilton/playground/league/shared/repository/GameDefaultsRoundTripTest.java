package com.wilton.playground.league.shared.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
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
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import jakarta.persistence.EntityManager;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;

class GameDefaultsRoundTripTest extends AbstractDataJpaTest {

    @Autowired
    private LeagueRepository leagueRepository;

    @Autowired
    private GameSeriesRepository gameSeriesRepository;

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
            Long groupId = seedGroup("series-group", creatorId);

            GameSeries series = new GameSeries();
            series.setGroupId(groupId);
            series.setName("Tuesday Hoops");
            series.setRrule("FREQ=WEEKLY");
            series.setDtstart(LocalDateTime.parse("2025-01-08T10:00"));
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
            Long creatorId = seedUser("forward-compat-creator");
            Long orgId = seedOrganization("forward-compat-org", creatorId);
            Long chatRoomId = seedChatRoom("forward-compat-chat");
            Long leagueId = ((Number) entityManager
                            .createNativeQuery(
                                    "INSERT INTO league (organization_id, slug, name, sport_type, timezone, chat_room_id, created_by_id, game_defaults) "
                                            + "VALUES (:orgId, 'forward-lg', 'League', 'BASKETBALL', 'UTC', :chatRoomId, :creatorId, "
                                            + "'{\"sport\":\"BASKETBALL\",\"format\":\"FIVE_ON_FIVE\",\"periods\":4,\"future_field\":\"x\"}'::jsonb) RETURNING id")
                            .setParameter("orgId", orgId)
                            .setParameter("chatRoomId", chatRoomId)
                            .setParameter("creatorId", creatorId)
                            .getSingleResult())
                    .longValue();
            entityManager.flush();
            entityManager.clear();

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
        Long orgId = seedOrganization(sport + "-org", creatorId);
        Long chatRoomId = seedChatRoom(sport + "-chat");

        League league = new League();
        league.setOrganizationId(orgId);
        league.setSlug(sport + "-lg");
        league.setName("Test League " + sport);
        league.setSportType(sport);
        league.setVisibility(LeagueVisibility.PUBLIC);
        league.setStatus(LeagueStatus.ACTIVE);
        league.setTimezone("America/New_York");
        league.setChatRoomId(chatRoomId);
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

    private Long seedGroup(String slug, Long creatorId) {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO casual_group (slug, name, timezone, created_by_id) "
                                + "VALUES (:slug, :slug, 'America/New_York', :creatorId) RETURNING id")
                        .setParameter("slug", slug)
                        .setParameter("creatorId", creatorId)
                        .getSingleResult())
                .longValue();
    }

    private Long seedOrganization(String slug, Long creatorId) {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO organization (slug, name, created_by_id) "
                                + "VALUES (:slug, :slug, :creatorId) RETURNING id")
                        .setParameter("slug", slug)
                        .setParameter("creatorId", creatorId)
                        .getSingleResult())
                .longValue();
    }

    private Long seedChatRoom(String name) {
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO chat_room (room_type, name, last_message_date) VALUES ('GROUP', :name, now()) RETURNING id")
                        .setParameter("name", name)
                        .getSingleResult())
                .longValue();
    }
}
