package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.repository.CommunityRows;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameKind;
import com.wilton.playground.core.domain.GameSide;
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
    private GameSideRepository gameSideRepository;

    @Autowired
    private PlaygroundUserRepository playgroundUserRepository;

    @Autowired
    private EntityManager entityManager;

    @Nested
    class GameNewColumns {

        @Test
        void sourceSeriesIdAndOccurrenceDateRoundTrip() {
            Long seriesId = seedGameSeries();
            Game saved = gameRepository.save(gameOfSeries(seriesId, LocalDate.of(2026, 5, 4)));

            entityManager.flush();
            entityManager.clear();

            Game reloaded = gameRepository.findById(saved.getId()).orElseThrow();
            assertThat(reloaded.getSourceSeriesId()).isEqualTo(seriesId);
            assertThat(reloaded.getSourceOccurrenceDate()).isEqualTo(LocalDate.of(2026, 5, 4));
        }

        @Test
        void sourceSeriesAtomicCheck_blocksSeriesIdWithoutDate() {
            gameRepository.save(gameOfSeries(seedGameSeries(), null));

            assertThatThrownBy(entityManager::flush)
                    .isInstanceOf(PersistenceException.class)
                    .hasStackTraceContaining("game_source_series_atomic");
        }

        @Test
        void aSeason_givesTheGameItsLeague() {
            Long leagueId = seedLeague();
            Long seasonId = new CommunityRows(jdbc).season(leagueId, "Season");
            Game game = newGame();
            game.setSeasonId(seasonId);
            game.setKind(GameKind.PLAYOFF);
            Game saved = gameRepository.save(game);

            entityManager.flush();
            entityManager.refresh(saved);

            assertThat(saved.getSeasonId()).isEqualTo(seasonId);
            assertThat(saved.getLeagueId()).isEqualTo(leagueId);
            assertThat(saved.getKind()).isEqualTo(GameKind.PLAYOFF);
            assertThat(saved.getGroupId()).isNull();
        }

        @Test
        void aGameThatBelongsToNothing_hasNoLeague() {
            Game saved = gameRepository.save(newGame());

            entityManager.flush();
            entityManager.refresh(saved);

            assertThat(saved.getLeagueId()).isNull();
        }
    }

    @Nested
    class SourceSeriesFinders {

        @Test
        void findBySourceSeriesIdAndSourceOccurrenceDate_matchesExactOccurrence() {
            Long seriesId = seedGameSeries();
            Game saved = gameRepository.save(gameOfSeries(seriesId, LocalDate.of(2026, 5, 4)));
            entityManager.flush();

            assertThat(gameRepository.findBySourceSeriesIdAndSourceOccurrenceDate(seriesId, LocalDate.of(2026, 5, 4)))
                    .map(Game::getId)
                    .contains(saved.getId());
            assertThat(gameRepository.findBySourceSeriesIdAndSourceOccurrenceDate(seriesId, LocalDate.of(2026, 5, 11)))
                    .isEmpty();
        }

        @Test
        void findBySourceSeriesIdAndSourceOccurrenceDateIn_returnsOnlyRequestedDates() {
            Long seriesId = seedGameSeries();
            for (LocalDate date : List.of(LocalDate.of(2026, 5, 4), LocalDate.of(2026, 5, 11))) {
                gameRepository.save(gameOfSeries(seriesId, date));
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
    class SideOfALeagueTeam {

        @Test
        void colorAndLeagueTeamIdRoundTrip() {
            Long leagueTeamId = seedLeagueTeam();
            GameSide saved = saveSide(leagueTeamId);

            GameSide reloaded = reload(saved);
            assertThat(reloaded.getColor()).isEqualTo("#FF0000");
            assertThat(reloaded.getLeagueTeamId()).isEqualTo(leagueTeamId);
        }

        @Test
        void aLeagueTeamThatDoesNotExist_isRefused() {
            assertThatThrownBy(() -> saveSide(99L))
                    .isInstanceOf(PersistenceException.class)
                    .hasStackTraceContaining("game_side_league_team_id_fkey");
        }

        @Test
        void aDeletedLeagueTeam_leavesTheSide_withoutItsLink() {
            Long leagueTeamId = seedLeagueTeam();
            GameSide saved = saveSide(leagueTeamId);

            jdbc.update("DELETE FROM league_team WHERE id = ?", leagueTeamId);

            GameSide reloaded = reload(saved);
            assertThat(reloaded.getName()).isEqualTo("Home");
            assertThat(reloaded.getLeagueTeamId()).isNull();
        }

        private GameSide saveSide(Long leagueTeamId) {
            GameSide side = new GameSide();
            side.setGame(gameRepository.save(newGame()));
            side.setSideNumber(1);
            side.setName("Home");
            side.setColor("#FF0000");
            side.setLeagueTeamId(leagueTeamId);
            gameSideRepository.save(side);
            entityManager.flush();
            return side;
        }

        private GameSide reload(GameSide side) {
            entityManager.clear();
            return gameSideRepository.findById(side.getId()).orElseThrow();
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

    private Game gameOfSeries(Long seriesId, LocalDate date) {
        Game game = newGame();
        game.setGroupId(jdbc.queryForObject("SELECT group_id FROM game_series WHERE id = ?", Long.class, seriesId));
        game.setSourceSeriesId(seriesId);
        game.setSourceOccurrenceDate(date);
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

    private Long seedGameSeries() {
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

    private Long seedLeagueTeam() {
        Long seasonId = jdbc.queryForObject(
                "INSERT INTO season (league_id, name) VALUES (?, 'Season') RETURNING id", Long.class, seedLeague());
        return jdbc.queryForObject(
                "INSERT INTO league_team (season_id, name) VALUES (?, 'Home') RETURNING id", Long.class, seasonId);
    }
}
