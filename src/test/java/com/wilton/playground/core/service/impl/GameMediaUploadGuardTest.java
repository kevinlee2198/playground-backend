package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.UploadTargetDecision;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.slf4j.LoggerFactory;

class GameMediaUploadGuardTest {

    private static final Long GAME_ID = 7L;
    private static final GameQuestion ADD_MEDIA = GameQuestion.ofGame(GAME_ID, GameAction.ADD_MEDIA);

    private final PlaygroundPrincipal principal = TestConstants.principal(1L);

    @Mock
    private GameRepository gameRepository;

    @Mock
    private GameService gameService;

    @Mock
    private GameActions gameActions;

    private GameMediaUploadGuard guard;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        guard = new GameMediaUploadGuard(gameRepository, gameService, gameActions);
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
    void unreadableGame_isNotFound_beforeTheRule() {
        Game game = stubGame();
        when(gameService.isReadable(game, principal)).thenReturn(false);

        assertThat(check()).isEqualTo(new UploadTargetDecision.NotFound());
        verifyNoInteractions(gameActions);
    }

    @Test
    void refusedByTheRule_isDenied() {
        when(gameService.isReadable(stubGame(), principal)).thenReturn(true);
        mayAddMedia(false);

        assertThat(check()).isEqualTo(new UploadTargetDecision.Denied());
    }

    @Test
    void allowedByTheRule_isAllowed() {
        when(gameService.isReadable(stubGame(), principal)).thenReturn(true);
        mayAddMedia(true);

        assertThat(check()).isEqualTo(new UploadTargetDecision.Allowed());
    }

    @Nested
    class DenialLogging {

        @Test
        void unreadableGame_logsReadNotFound() {
            Game game = stubGame();
            when(gameService.isReadable(game, principal)).thenReturn(false);

            assertThat(warningsDuringCheck())
                    .containsExactly("authz_denied principalId=1 kind=game id=7 action=READ outcome=NOT_FOUND");
        }

        @Test
        void createDenied_logsCreateDenied() {
            when(gameService.isReadable(stubGame(), principal)).thenReturn(true);
            mayAddMedia(false);

            assertThat(warningsDuringCheck())
                    .containsExactly("authz_denied principalId=1 kind=game id=7 action=CREATE outcome=DENIED");
        }

        @Test
        void allowed_logsNothing() {
            when(gameService.isReadable(stubGame(), principal)).thenReturn(true);
            mayAddMedia(true);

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

    private void mayAddMedia(boolean allowed) {
        when(gameActions.can(Set.of(ADD_MEDIA), principal)).thenReturn(Map.of(ADD_MEDIA, allowed));
    }

    private Game stubGame() {
        Game game = new Game();
        game.setId(GAME_ID);
        when(gameRepository.findById(GAME_ID)).thenReturn(Optional.of(game));
        return game;
    }
}
