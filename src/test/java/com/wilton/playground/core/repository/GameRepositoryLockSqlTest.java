package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.core.domain.Game;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * Pins the SQL Hibernate emits for the game-row lock finders. Behavioural lock tests cannot see a lost
 * {@code ORDER BY} (tiny tables come back in id order anyway) or a silent upgrade to {@code FOR UPDATE}.
 * SQL logging is switched on at runtime so this class shares the cached {@link AbstractDataJpaTest} context.
 */
@ExtendWith(OutputCaptureExtension.class)
class GameRepositoryLockSqlTest extends AbstractDataJpaTest {

    private static final String SQL_LOGGER = "org.hibernate.SQL";
    private static final String SINGLE_GAME_AS_LOGGED = GameLockSql.SINGLE_GAME.replace("$1", "?");

    @Autowired
    private GameRepository gameRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private LoggingSystem loggingSystem;

    @BeforeEach
    void enableSqlLogging() {
        loggingSystem.setLogLevel(SQL_LOGGER, LogLevel.DEBUG);
    }

    @AfterEach
    void restoreSqlLogging() {
        loggingSystem.setLogLevel(SQL_LOGGER, null);
    }

    @Test
    void findWithLockById_rendersForNoKeyUpdate(CapturedOutput output) {
        Long id = insertGame();
        int start = output.getOut().length();

        assertThat(gameRepository.findWithLockById(id)).isPresent();

        assertThat(gameSelect(output, start)).containsPattern("for no key update( of \\S+)?$");
    }

    @Test
    void findWithLockByIdInOrderByIdAsc_rendersOrderByIdThenForNoKeyUpdate(CapturedOutput output) {
        Long a = insertGame();
        Long b = insertGame();
        int start = output.getOut().length();

        List<Game> locked = gameRepository.findWithLockByIdInOrderByIdAsc(Set.of(b, a));

        assertThat(locked).extracting(Game::getId).containsExactly(a, b);
        assertThat(gameSelect(output, start))
                .containsPattern("order by \\S+\\.id( asc)? for no key update( of \\S+)?$")
                .doesNotContain("distinct");
    }

    @Test
    void findWithLockById_rendersTheSingleGameFragment(CapturedOutput output) {
        Long id = insertGame();
        int start = output.getOut().length();

        gameRepository.findWithLockById(id);

        assertThat(gameSelect(output, start))
                .contains(SINGLE_GAME_AS_LOGGED)
                .doesNotContain(GameLockSql.GAMES_IN_ID_ORDER)
                .doesNotContain(GameLockSql.GAMES_SHARE_IN_ID_ORDER);
    }

    @Test
    void findWithLockByIdInOrderByIdAsc_rendersTheOrderedFragment(CapturedOutput output) {
        Long a = insertGame();
        Long b = insertGame();
        int start = output.getOut().length();

        gameRepository.findWithLockByIdInOrderByIdAsc(Set.of(a, b));

        assertThat(gameSelect(output, start))
                .contains(GameLockSql.GAMES_IN_ID_ORDER)
                .doesNotContain(SINGLE_GAME_AS_LOGGED)
                .doesNotContain(GameLockSql.GAMES_SHARE_IN_ID_ORDER);
    }

    @Test
    void findWithShareLockByIdInOrderByIdAsc_rendersOrderByIdThenForShare(CapturedOutput output) {
        Long a = insertGame();
        Long b = insertGame();
        int start = output.getOut().length();

        List<Game> locked = gameRepository.findWithShareLockByIdInOrderByIdAsc(Set.of(b, a));

        assertThat(locked).extracting(Game::getId).containsExactly(a, b);
        assertThat(gameSelect(output, start))
                .containsPattern("order by \\S+\\.id( asc)? for share( of \\S+)?$")
                .contains(GameLockSql.GAMES_SHARE_IN_ID_ORDER)
                .doesNotContain(SINGLE_GAME_AS_LOGGED)
                .doesNotContain(GameLockSql.GAMES_IN_ID_ORDER)
                .doesNotContain("distinct");
    }

    private static String gameSelect(CapturedOutput output, int start) {
        List<String> selects = output.getOut()
                .substring(start)
                .lines()
                .filter(line -> line.contains(SQL_LOGGER) && line.contains(" from game "))
                .toList();
        assertThat(selects).hasSize(1);
        return selects.getFirst().strip();
    }

    private Long insertGame() {
        return ((Number) entityManager
                        .createNativeQuery("INSERT INTO game (sport_type, game_status, start_date, time_zone)"
                                + " VALUES ('BASKETBALL', 'SCHEDULED', NOW(), 'UTC') RETURNING id")
                        .getSingleResult())
                .longValue();
    }
}
