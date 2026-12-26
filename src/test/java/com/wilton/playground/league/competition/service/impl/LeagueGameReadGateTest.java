package com.wilton.playground.league.competition.service.impl;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class LeagueGameReadGateTest {

    private static final Long GAME_ID = 7L;
    private static final Long LEAGUE_ID = 10L;

    @Mock
    private GameService gameService;

    @Mock
    private LeagueRepository leagueRepository;

    @Mock
    private TeamInstanceRepository teamInstanceRepository;

    @Mock
    private LeaguePermissionContext permissionContext;

    private LeagueGameReadGate gate;
    private PlaygroundPrincipal principal;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        gate = new LeagueGameReadGate(gameService, leagueRepository, teamInstanceRepository, permissionContext);
        principal = new PlaygroundPrincipal(
                1L,
                "user1",
                "user1@example.com",
                "First",
                "Last",
                "User 1",
                Set.of(new SimpleGrantedAuthority("ROLE_USER")),
                Locale.US,
                new ConcurrentHashMap<>());
    }

    private static Game leagueGame(Long leagueId) {
        Game game = new Game();
        game.setLeagueId(leagueId);
        return game;
    }

    @Nested
    class RequireReadableLeagueGame {

        @Test
        void getGameDenied_throwsGameNotFound() {
            when(gameService.getGame(GAME_ID, principal)).thenThrow(new AccessDeniedException("nope"));

            assertThatThrownBy(() -> gate.requireReadableLeagueGame(GAME_ID, principal))
                    .isInstanceOf(GameNotFoundException.class);
        }

        @Test
        void gameMissing_throwsGameNotFound() {
            when(gameService.getGame(GAME_ID, principal)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> gate.requireReadableLeagueGame(GAME_ID, principal))
                    .isInstanceOf(GameNotFoundException.class);
        }

        @Test
        void casualGameWithoutLeague_throwsGameNotFound() {
            when(gameService.getGame(GAME_ID, principal)).thenReturn(Optional.of(leagueGame(null)));

            assertThatThrownBy(() -> gate.requireReadableLeagueGame(GAME_ID, principal))
                    .isInstanceOf(GameNotFoundException.class);
        }

        @Test
        void leagueReadDenied_throwsGameNotFound() {
            when(gameService.getGame(GAME_ID, principal)).thenReturn(Optional.of(leagueGame(LEAGUE_ID)));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(new League()));
            when(teamInstanceRepository.findByGame_IdIn(List.of(GAME_ID))).thenReturn(List.of());
            when(permissionContext.gameResultResource(any(), any(), any())).thenReturn(mock(PermissionResource.class));
            doThrow(new GameNotFoundException()).when(permissionContext).requireReadable(any(), any(), any());

            assertThatThrownBy(() -> gate.requireReadableLeagueGame(GAME_ID, principal))
                    .isInstanceOf(GameNotFoundException.class);
        }

        @Test
        void readableLeagueGame_passes() {
            when(gameService.getGame(GAME_ID, principal)).thenReturn(Optional.of(leagueGame(LEAGUE_ID)));
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(new League()));
            when(teamInstanceRepository.findByGame_IdIn(List.of(GAME_ID))).thenReturn(List.of());
            when(permissionContext.gameResultResource(any(), any(), any())).thenReturn(mock(PermissionResource.class));

            assertThatCode(() -> gate.requireReadableLeagueGame(GAME_ID, principal))
                    .doesNotThrowAnyException();
        }
    }
}
