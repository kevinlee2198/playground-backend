package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.repository.CommunityRows;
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
import org.springframework.jdbc.core.JdbcTemplate;

class GameLeagueColumnsRoundTripTest extends AbstractDataJpaTest {

    @Autowired
    private JdbcTemplate jdbc;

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
            team.setSideNumber(1);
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

    private Game newGame() {
        Game game = new Game();
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-04-19T18:00:00Z"));
        game.setTimeZone("UTC");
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
        Long groupId = new CommunityRows(jdbc).group(creatorId, "Core Test");
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO game_series (group_id, rrule, dtstart, duration_minutes, sport_type, game_defaults) "
                                        + "VALUES (:groupId, 'FREQ=WEEKLY', '2026-04-20T18:00', 90, 'BASKETBALL', "
                                        + "'{\"sport\":\"BASKETBALL\",\"format\":\"FIVE_ON_FIVE\",\"periods\":4}'::jsonb) RETURNING id")
                        .setParameter("groupId", groupId)
                        .getSingleResult())
                .longValue();
    }

    private Long seedLeague() {
        Long creatorId = 61L;
        insertUser(creatorId, "core-league-creator");
        CommunityRows rows = new CommunityRows(jdbc);
        return rows.league(rows.organization(creatorId, "Org"), creatorId, "League");
    }

    private Long seedCasualGroup() {
        Long creatorId = 62L;
        insertUser(creatorId, "core-grp-creator");
        return new CommunityRows(jdbc).group(creatorId, "Core Test");
    }
}
