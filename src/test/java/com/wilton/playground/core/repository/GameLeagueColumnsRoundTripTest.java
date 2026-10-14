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
import java.util.List;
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
            assertThat(reloaded.getSourceSeriesId()).isEqualTo(seriesId);
            assertThat(reloaded.getSourceOccurrenceDate()).isEqualTo(LocalDate.of(2026, 5, 4));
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
    class SourceSeriesFinders {

        @Test
        void findBySourceSeriesIdAndSourceOccurrenceDate_matchesExactOccurrence() {
            Long seriesId = seedGameSeriesWithoutGroup();
            Game game = newGame();
            game.setSourceSeriesId(seriesId);
            game.setSourceOccurrenceDate(LocalDate.of(2026, 5, 4));
            Game saved = gameRepository.save(game);
            entityManager.flush();

            assertThat(gameRepository.findBySourceSeriesIdAndSourceOccurrenceDate(seriesId, LocalDate.of(2026, 5, 4)))
                    .map(Game::getId)
                    .contains(saved.getId());
            assertThat(gameRepository.findBySourceSeriesIdAndSourceOccurrenceDate(seriesId, LocalDate.of(2026, 5, 11)))
                    .isEmpty();
        }

        @Test
        void findBySourceSeriesIdAndSourceOccurrenceDateIn_returnsOnlyRequestedDates() {
            Long seriesId = seedGameSeriesWithoutGroup();
            for (LocalDate date : List.of(LocalDate.of(2026, 5, 4), LocalDate.of(2026, 5, 11))) {
                Game game = newGame();
                game.setSourceSeriesId(seriesId);
                game.setSourceOccurrenceDate(date);
                gameRepository.save(game);
            }
            entityManager.flush();

            List<Game> found = gameRepository.findBySourceSeriesIdAndSourceOccurrenceDateIn(
                    seriesId, List.of(LocalDate.of(2026, 5, 11), LocalDate.of(2026, 5, 18)));

            assertThat(found).extracting(Game::getSourceOccurrenceDate).containsExactly(LocalDate.of(2026, 5, 11));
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
            assertThat(reloaded.getColor()).isEqualTo("#FF0000");
            assertThat(reloaded.getSourceTeamId()).isEqualTo(99L);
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
        Long chatRoomId = insertChatRoom("core-test");
        Long groupId = insertCasualGroup("core-grp", chatRoomId, creatorId);
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO game_series (group_id, rrule, dtstart, duration_minutes, sport_type, game_defaults) "
                                        + "VALUES (:groupId, 'FREQ=WEEKLY', '2026-04-20T18:00:00Z', 90, 'BASKETBALL', "
                                        + "'{\"sport\":\"BASKETBALL\",\"format\":\"FIVE_ON_FIVE\",\"periods\":4}'::jsonb) RETURNING id")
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
        Long chatRoomId = insertChatRoom("core-lg-chat");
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
        Long chatRoomId = insertChatRoom("core-grp2-chat");
        return insertCasualGroup("core-grp2", chatRoomId, creatorId);
    }

    private Long insertChatRoom(String name) {
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO chat_room (name, room_type) VALUES (:name, 'GROUP') RETURNING id")
                        .setParameter("name", name)
                        .getSingleResult())
                .longValue();
    }

    private Long insertCasualGroup(String slug, Long chatRoomId, Long creatorId) {
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO casual_group (slug, name, timezone, chat_room_id, created_by_id) "
                                        + "VALUES (:slug, 'Core Test', 'America/Los_Angeles', :chatRoomId, :creatorId) RETURNING id")
                        .setParameter("slug", slug)
                        .setParameter("chatRoomId", chatRoomId)
                        .setParameter("creatorId", creatorId)
                        .getSingleResult())
                .longValue();
    }
}
