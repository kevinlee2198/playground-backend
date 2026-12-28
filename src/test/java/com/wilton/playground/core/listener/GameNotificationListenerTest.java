package com.wilton.playground.core.listener;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.event.GameStartedEvent;
import com.wilton.playground.core.service.dto.event.GameStartedNotificationEvent;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;

class GameNotificationListenerTest {

    @Mock
    private GameService gameService;

    @Mock
    private GameMetadataService gameMetadataService;

    @Mock
    private GameParticipantService gameParticipantService;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    @Mock
    private PlaygroundUserService playgroundUserService;

    private GameNotificationListener listener;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        listener = new GameNotificationListener(
                gameService,
                gameMetadataService,
                gameParticipantService,
                applicationEventPublisher,
                playgroundUserService);
    }

    @Test
    void theNotificationEventKeepsTheIdOfTheStart() {
        IndividualParticipant participant = new IndividualParticipant();
        participant.setUserId(9L);
        Game game = new Game();
        game.setId(5L);
        game.setIndividualParticipants(Set.of(participant));
        PlaygroundUser user = new PlaygroundUser();
        user.setId(9L);
        when(gameService.getGameStrict(5L, SecurityUtil.getSystemUser())).thenReturn(game);
        TennisGameMetadata singles = new TennisGameMetadata();
        singles.setFormat(TennisFormat.SINGLES);
        when(gameMetadataService.getGameMetadata(game)).thenReturn(singles);
        when(playgroundUserService.getUsers(eq(Set.of(9L)), any(), any()))
                .thenReturn(Window.from(List.of(user), _ -> ScrollPosition.keyset(), false));
        GameStartedEvent event = new GameStartedEvent(5L);

        listener.onGameStart(event);

        verify(applicationEventPublisher)
                .publishEvent(new GameStartedNotificationEvent(event.eventId(), 5L, List.of(9L)));
    }
}
