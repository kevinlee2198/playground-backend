package com.wilton.playground.league.competition.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.PickleballFormat;
import com.wilton.playground.core.domain.sport.PickleballScoringType;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.service.dto.LeagueGameDefaults;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Pins the JSONB-on-sealed-interface storage choice for {@code League.gameDefaults}.
 *
 * <p>This pattern is unprecedented in the codebase — existing JSONB columns store
 * {@code Map<String, Object>}, not a typed sealed interface with Jackson polymorphism. The
 * decision gate for PR 7 step H4 commit 1 is: if any of these round-trips fail under the chosen
 * Jackson configuration, fall back to per-column storage before building the rest of H4 on top.
 */
class LeagueGameDefaultsRoundTripTest extends AbstractDataJpaTest {

    @Autowired
    private LeagueRepository leagueRepository;

    @Autowired
    private EntityManager entityManager;

    @Nested
    class GameDefaultsRoundTrip {

        @Test
        void basketballVariantRoundTrips() {
            Long leagueId = saveLeague(
                    SportType.BASKETBALL, new LeagueGameDefaults.Basketball(BasketballFormat.FIVE_ON_FIVE, 4));
            entityManager.flush();
            entityManager.clear();

            League reloaded = leagueRepository.findById(leagueId).orElseThrow();
            LeagueGameDefaults defaults = reloaded.getGameDefaults();
            assertThat(defaults).isInstanceOf(LeagueGameDefaults.Basketball.class);
            LeagueGameDefaults.Basketball basketball = (LeagueGameDefaults.Basketball) defaults;
            assertThat(basketball.format()).isEqualTo(BasketballFormat.FIVE_ON_FIVE);
            assertThat(basketball.periods()).isEqualTo(4);
            assertThat(basketball.sport()).isEqualTo(SportType.BASKETBALL);
        }

        @Test
        void tennisVariantRoundTrips_includingBooleanField() {
            Long leagueId = saveLeague(SportType.TENNIS, new LeagueGameDefaults.Tennis(TennisFormat.SINGLES, 3, true));
            entityManager.flush();
            entityManager.clear();

            League reloaded = leagueRepository.findById(leagueId).orElseThrow();
            LeagueGameDefaults defaults = reloaded.getGameDefaults();
            assertThat(defaults).isInstanceOf(LeagueGameDefaults.Tennis.class);
            LeagueGameDefaults.Tennis tennis = (LeagueGameDefaults.Tennis) defaults;
            assertThat(tennis.format()).isEqualTo(TennisFormat.SINGLES);
            assertThat(tennis.bestOf()).isEqualTo(3);
            assertThat(tennis.tiebreakFinalSet()).isTrue();
        }

        @Test
        void pickleballVariantRoundTrips_allFields() {
            Long leagueId = saveLeague(
                    SportType.PICKLEBALL,
                    new LeagueGameDefaults.Pickleball(
                            PickleballFormat.SINGLES, 3, 11, true, PickleballScoringType.RALLY));
            entityManager.flush();
            entityManager.clear();

            League reloaded = leagueRepository.findById(leagueId).orElseThrow();
            LeagueGameDefaults defaults = reloaded.getGameDefaults();
            assertThat(defaults).isInstanceOf(LeagueGameDefaults.Pickleball.class);
            LeagueGameDefaults.Pickleball pickleball = (LeagueGameDefaults.Pickleball) defaults;
            assertThat(pickleball.format()).isEqualTo(PickleballFormat.SINGLES);
            assertThat(pickleball.bestOf()).isEqualTo(3);
            assertThat(pickleball.pointsPerGame()).isEqualTo(11);
            assertThat(pickleball.winByTwo()).isTrue();
            assertThat(pickleball.scoringType()).isEqualTo(PickleballScoringType.RALLY);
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
            // Insert a raw JSONB blob containing an extra unknown field. The
            // @JsonIgnoreProperties(ignoreUnknown = true) annotation on LeagueGameDefaults must
            // tolerate this so that adding a new variant field later doesn't break old rows.
            // Property names are snake_case per Spring's SNAKE_CASE naming strategy on the
            // shared ObjectMapper used by the JSONB FormatMapper.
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
            assertThat(reloaded.getGameDefaults()).isInstanceOf(LeagueGameDefaults.Basketball.class);
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private Long saveLeague(SportType sport, LeagueGameDefaults defaults) {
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
        // GROUP type avoids the chat_room_owner_by_type CHECK that requires LEAGUE chat rooms
        // to back-populate league_id. league.chat_room_id FK doesn't constrain on type, so
        // this is structurally valid for the smoke test (semantically meaningless).
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO chat_room (room_type, name) VALUES ('GROUP', :name) RETURNING id")
                        .setParameter("name", name)
                        .getSingleResult())
                .longValue();
    }
}
