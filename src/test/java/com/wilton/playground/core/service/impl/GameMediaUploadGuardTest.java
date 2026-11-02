package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameMediaService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.UploadTargetDecision;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.slf4j.LoggerFactory;

class GameMediaUploadGuardTest {

    private static final Long GAME_ID = 7L;

    private final PlaygroundPrincipal principal = TestConstants.principal(1L);

    @Mock
    private GameRepository gameRepository;

    @Mock
    private GameService gameService;

    @Mock
    private GameMediaCreateCheck createCheck;

    private GameMediaUploadGuard guard;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        guard = new GameMediaUploadGuard(gameRepository, gameService, createCheck);
    }

    @Test
    void claimsOnlyGameMedia() {
        assertThat(guard.purposes()).containsExactly(UploadPurpose.GAME_MEDIA);
    }

    @Test
    void missingGame_isNotFound() {
        when(gameRepository.findById(GAME_ID)).thenReturn(Optional.empty());

        assertThat(check()).isEqualTo(new UploadTargetDecision.NotFound());
    }

    @Test
    void unreadableGame_isNotFound_beforeCreateCheck() {
        Game game = stubGame(GameStatus.IN_PROGRESS);
        when(gameService.isReadable(game, principal)).thenReturn(false);

        assertThat(check()).isEqualTo(new UploadTargetDecision.NotFound());
        verifyNoInteractions(createCheck);
    }

    @Test
    void createDenied_isDenied_evenOnScheduledGame() {
        Game game = stubGame(GameStatus.SCHEDULED);
        when(gameService.isReadable(game, principal)).thenReturn(true);
        when(createCheck.allows(game, principal)).thenReturn(false);

        assertThat(check()).isEqualTo(new UploadTargetDecision.Denied());
    }

    @ParameterizedTest
    @EnumSource(GameStatus.class)
    void participant_isAllowedExactlyInMediaAddStatuses(GameStatus status) {
        Game game = stubGame(status);
        when(gameService.isReadable(game, principal)).thenReturn(true);
        when(createCheck.allows(game, principal)).thenReturn(true);

        UploadTargetDecision expected = GameMediaService.MEDIA_ADD_STATUSES.contains(status)
                ? new UploadTargetDecision.Allowed()
                : new UploadTargetDecision.Unavailable("TARGET_NOT_ACCEPTING_MEDIA");
        assertThat(check()).isEqualTo(expected);
    }

    @Nested
    class DenialLogging {

        @Test
        void unreadableGame_logsReadNotFound() {
            Game game = stubGame(GameStatus.IN_PROGRESS);
            when(gameService.isReadable(game, principal)).thenReturn(false);

            assertThat(warningsDuringCheck())
                    .containsExactly("authz_denied principalId=1 kind=game id=7 action=READ outcome=NOT_FOUND");
        }

        @Test
        void createDenied_logsCreateDenied() {
            Game game = stubGame(GameStatus.IN_PROGRESS);
            when(gameService.isReadable(game, principal)).thenReturn(true);
            when(createCheck.allows(game, principal)).thenReturn(false);

            assertThat(warningsDuringCheck())
                    .containsExactly("authz_denied principalId=1 kind=game id=7 action=CREATE outcome=DENIED");
        }

        @Test
        void lifecycleRefusal_isNotADenial_andIsNotLogged() {
            Game game = stubGame(GameStatus.SCHEDULED);
            when(gameService.isReadable(game, principal)).thenReturn(true);
            when(createCheck.allows(game, principal)).thenReturn(true);

            assertThat(warningsDuringCheck()).isEmpty();
        }

        private List<String> warningsDuringCheck() {
            Logger logger = (Logger) LoggerFactory.getLogger(GameMediaUploadGuard.class);
            ListAppender<ILoggingEvent> appender = new ListAppender<>();
            appender.start();
            logger.addAppender(appender);
            try {
                check();
            } finally {
                logger.detachAppender(appender);
            }
            return appender.list.stream()
                    .filter(event -> event.getLevel() == Level.WARN)
                    .map(ILoggingEvent::getFormattedMessage)
                    .toList();
        }
    }

    private UploadTargetDecision check() {
        return guard.check(UploadPurpose.GAME_MEDIA, GAME_ID, principal);
    }

    private Game stubGame(GameStatus status) {
        Game game = new Game();
        game.setId(GAME_ID);
        game.setGameStatus(status);
        when(gameRepository.findById(GAME_ID)).thenReturn(Optional.of(game));
        return game;
    }
}
