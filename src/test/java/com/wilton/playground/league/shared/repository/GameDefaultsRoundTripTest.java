package com.wilton.playground.league.shared.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.PickleballFormat;
import com.wilton.playground.core.domain.sport.PickleballScoringType;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.shared.service.dto.GameDefaults;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class GameDefaultsRoundTripTest extends AbstractDataJpaTest {

    @Autowired
    private LeagueRepository leagueRepository;

    @Autowired
    private GameSeriesRepository gameSeriesRepository;

    @Autowired
    private EntityManager entityManager;

    @Nested
    class GameDefaultsRoundTrip {

        @Test
        void basketballVariantRoundTrips() {
            Long leagueId =
                    saveLeague(SportType.BASKETBALL, new GameDefaults.Basketball(BasketballFormat.FIVE_ON_FIVE, 4));
            entityManager.flush();
            entityManager.clear();

            League reloaded = leagueRepository.findById(leagueId).orElseThrow();
            GameDefaults defaults = reloaded.getGameDefaults();
            assertThat(defaults).isInstanceOf(GameDefaults.Basketball.class);
            GameDefaults.Basketball basketball = (GameDefaults.Basketball) defaults;
            assertThat(basketball.format()).isEqualTo(BasketballFormat.FIVE_ON_FIVE);
            assertThat(basketball.periods()).isEqualTo(4);
            assertThat(basketball.sport()).isEqualTo(SportType.BASKETBALL);
        }

        @Test
        void tennisVariantRoundTrips_includingBooleanField() {
            Long leagueId = saveLeague(SportType.TENNIS, new GameDefaults.Tennis(TennisFormat.SINGLES, 3, true));
            entityManager.flush();
            entityManager.clear();

            League reloaded = leagueRepository.findById(leagueId).orElseThrow();
            GameDefaults defaults = reloaded.getGameDefaults();
            assertThat(defaults).isInstanceOf(GameDefaults.Tennis.class);
            GameDefaults.Tennis tennis = (GameDefaults.Tennis) defaults;
            assertThat(tennis.format()).isEqualTo(TennisFormat.SINGLES);
            assertThat(tennis.bestOf()).isEqualTo(3);
            assertThat(tennis.tiebreakFinalSet()).isTrue();
        }

        @Test
        void pickleballVariantRoundTrips_allFields() {
            Long leagueId = saveLeague(
                    SportType.PICKLEBALL,
                    new GameDefaults.Pickleball(PickleballFormat.SINGLES, 3, 11, true, PickleballScoringType.RALLY));
            entityManager.flush();
            entityManager.clear();

            League reloaded = leagueRepository.findById(leagueId).orElseThrow();
            GameDefaults defaults = reloaded.getGameDefaults();
            assertThat(defaults).isInstanceOf(GameDefaults.Pickleball.class);
            GameDefaults.Pickleball pickleball = (GameDefaults.Pickleball) defaults;
            assertThat(pickleball.format()).isEqualTo(PickleballFormat.SINGLES);
            assertThat(pickleball.bestOf()).isEqualTo(3);
            assertThat(pickleball.pointsPerGame()).isEqualTo(11);
            assertThat(pickleball.winByTwo()).isTrue();
            assertThat(pickleball.scoringType()).isEqualTo(PickleballScoringType.RALLY);
        }

        @Test
        void gameSeriesVariantRoundTrips() {
            Long creatorId = seedUser("series-creator");
            Long groupId = seedGroup("series-group", creatorId);

            GameSeries series = new GameSeries();
            series.setGroupId(groupId);
            series.setName("Tuesday Hoops");
            series.setRrule("FREQ=WEEKLY");
            series.setDtstart(Instant.parse("2025-01-08T15:00:00Z"));
            series.setDurationMinutes(90);
            series.setSportType(SportType.BASKETBALL);
            series.setGameDefaults(new GameDefaults.Basketball(BasketballFormat.THREE_ON_THREE, 2));
            Long seriesId = gameSeriesRepository.save(series).getId();
            entityManager.flush();
            entityManager.clear();

            GameSeries reloaded = gameSeriesRepository.findById(seriesId).orElseThrow();
            GameDefaults defaults = reloaded.getGameDefaults();
            assertThat(defaults).isInstanceOf(GameDefaults.Basketball.class);
            GameDefaults.Basketball basketball = (GameDefaults.Basketball) defaults;
            assertThat(basketball.format()).isEqualTo(BasketballFormat.THREE_ON_THREE);
            assertThat(basketball.periods()).isEqualTo(2);
        }

        @Test
        void nullDefaultsRoundTrip_forUnschedulableSports() {
            Long leagueId = saveLeague(SportType.SOFTBALL, null);
            entityManager.flush();
            entityManager.clear();

            League reloaded = leagueRepository.findById(leagueId).orElseThrow();
            assertThat(reloaded.getGameDefaults()).isNull();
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

            League reloaded = leagueRepository.findById(leagueId).orElseThrow();
            assertThat(reloaded.getGameDefaults()).isInstanceOf(GameDefaults.Basketball.class);
        }
    }

    private Long saveLeague(SportType sport, GameDefaults defaults) {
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
                                "INSERT INTO chat_room (room_type, name) VALUES ('GROUP', :name) RETURNING id")
                        .setParameter("name", name)
                        .getSingleResult())
                .longValue();
    }
}
