package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class GameLeagueColumnsRoundTripTest extends AbstractDataJpaTest {

    @Autowired
    private GameRepository gameRepository;

    @Autowired
    private TeamInstanceRepository teamInstanceRepository;

    @Autowired
    private PlaygroundUserRepository playgroundUserRepository;

    @Autowired
    private EntityManager entityManager;

    @Nested
    class GameNewColumns {

        @Test
        void sourceSeriesIdAndOccurrenceDateRoundTrip() {
            Long seriesId = seedGameSeriesWithoutGroup();

            Game game = newGame();
            game.setSourceSeriesId(seriesId);
            game.setSourceOccurrenceDate(LocalDate.of(2026, 5, 4));
            Game saved = gameRepository.save(game);

            entityManager.flush();
            entityManager.clear();

            Game reloaded = gameRepository.findById(saved.getId()).orElseThrow();
            assertThat(reloaded.getSourceSeriesId()).contains(seriesId);
            assertThat(reloaded.getSourceOccurrenceDate()).contains(LocalDate.of(2026, 5, 4));
        }

        @Test
        void sourceSeriesAtomicCheck_blocksSeriesIdWithoutDate() {
            Long seriesId = seedGameSeriesWithoutGroup();

            Game game = newGame();
            game.setSourceSeriesId(seriesId);
            gameRepository.save(game);

            assertThatThrownBy(entityManager::flush).isInstanceOf(PersistenceException.class);
        }

        @Test
        void leagueOrGroupNotBothCheck_blocksBoth() {
            Long leagueId = seedLeague();
            Long groupId = seedCasualGroup();

            Game game = newGame();
            game.setLeagueId(leagueId);
            game.setGroupId(groupId);
            gameRepository.save(game);

            assertThatThrownBy(entityManager::flush).isInstanceOf(PersistenceException.class);
        }
    }

    @Nested
    class ForfeitedStatus {

        @Test
        void persistsAndReloads() {
            Game game = newGame();
            game.setGameStatus(GameStatus.FORFEITED);
            Game saved = gameRepository.save(game);

            entityManager.flush();
            entityManager.clear();

            Game reloaded = gameRepository.findById(saved.getId()).orElseThrow();
            assertThat(reloaded.getGameStatus()).isEqualTo(GameStatus.FORFEITED);
        }
    }

    @Nested
    class TeamInstanceNewColumns {

        @Test
        void colorAndSourceTeamIdRoundTrip() {
            Game game = gameRepository.save(newGame());
            entityManager.flush();

            TeamInstance team = new TeamInstance();
            team.setGame(game);
            team.setName("Home");
            team.setColor("#FF0000");
            team.setSourceTeamId(99L);
            TeamInstance saved = teamInstanceRepository.save(team);

            entityManager.flush();
            entityManager.clear();

            TeamInstance reloaded =
                    teamInstanceRepository.findById(saved.getId()).orElseThrow();
            assertThat(reloaded.getColor()).contains("#FF0000");
            assertThat(reloaded.getSourceTeamId()).contains(99L);
        }
    }

    @Nested
    class PlaygroundUserIcalToken {

        @Test
        void uniquePartialIndex_blocksDuplicateNonNull() {
            PlaygroundUser alice = insertUser(70L, "ical-alice");
            alice.setIcalToken("token-abc");
            playgroundUserRepository.save(alice);
            entityManager.flush();

            PlaygroundUser bob = insertUser(71L, "ical-bob");
            bob.setIcalToken("token-abc");
            playgroundUserRepository.save(bob);

            assertThatThrownBy(entityManager::flush).isInstanceOf(PersistenceException.class);
        }

        @Test
        void nullTokensDoNotConflict() {
            insertUser(72L, "ical-carol");
            insertUser(73L, "ical-dave");
            entityManager.flush();

            assertThat(playgroundUserRepository.findById(72L)).isPresent();
            assertThat(playgroundUserRepository.findById(73L)).isPresent();
        }
    }

    private Game newGame() {
        Game game = new Game();
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-04-19T18:00:00Z"));
        return game;
    }

    private PlaygroundUser insertUser(Long id, String username) {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                                + "VALUES (:id, :sub, :username, 'Test', 'User', 'en')")
                .setParameter("id", id)
                .setParameter("sub", "core-sub-" + id)
                .setParameter("username", username)
                .executeUpdate();
        return playgroundUserRepository.findById(id).orElseThrow();
    }

    private Long seedGameSeriesWithoutGroup() {
        Long creatorId = 60L;
        insertUser(creatorId, "core-creator");
        Long chatRoomId = ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO chat_room (name, room_type) VALUES ('core-test', 'GROUP') RETURNING id")
                        .getSingleResult())
                .longValue();
        Long groupId = ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO casual_group (slug, name, timezone, chat_room_id, created_by_id) "
                                        + "VALUES ('core-grp', 'Core Test', 'America/Los_Angeles', :chatRoomId, :creatorId) RETURNING id")
                        .setParameter("chatRoomId", chatRoomId)
                        .setParameter("creatorId", creatorId)
                        .getSingleResult())
                .longValue();
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO game_series (group_id, rrule, dtstart, duration_minutes, sport_type) "
                                        + "VALUES (:groupId, 'FREQ=WEEKLY', '2026-04-20T18:00:00Z', 90, 'BASKETBALL') RETURNING id")
                        .setParameter("groupId", groupId)
                        .getSingleResult())
                .longValue();
    }

    private Long seedLeague() {
        Long creatorId = 61L;
        insertUser(creatorId, "core-league-creator");
        Long orgId = ((Number) entityManager
                        .createNativeQuery("INSERT INTO organization (slug, name, created_by_id) "
                                + "VALUES ('core-org', 'Org', :creatorId) RETURNING id")
                        .setParameter("creatorId", creatorId)
                        .getSingleResult())
                .longValue();
        Long chatRoomId = ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO chat_room (name, room_type) VALUES ('core-lg-chat', 'GROUP') RETURNING id")
                        .getSingleResult())
                .longValue();
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO league (organization_id, slug, name, sport_type, timezone, chat_room_id, created_by_id) "
                                        + "VALUES (:orgId, 'core-lg', 'League', 'BASKETBALL', 'America/Los_Angeles', :chatRoomId, :creatorId) RETURNING id")
                        .setParameter("orgId", orgId)
                        .setParameter("chatRoomId", chatRoomId)
                        .setParameter("creatorId", creatorId)
                        .getSingleResult())
                .longValue();
    }

    private Long seedCasualGroup() {
        Long creatorId = 62L;
        insertUser(creatorId, "core-grp-creator");
        Long chatRoomId = ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO chat_room (name, room_type) VALUES ('core-grp2-chat', 'GROUP') RETURNING id")
                        .getSingleResult())
                .longValue();
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO casual_group (slug, name, timezone, chat_room_id, created_by_id) "
                                        + "VALUES ('core-grp2', 'Grp2', 'America/Los_Angeles', :chatRoomId, :creatorId) RETURNING id")
                        .setParameter("chatRoomId", chatRoomId)
                        .setParameter("creatorId", creatorId)
                        .getSingleResult())
                .longValue();
    }
}
