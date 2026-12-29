package com.wilton.playground.core.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.repository.GamePlayerRepository;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class GameParticipantUserIdResolverTest {

    private GameParticipantUserIdResolver resolver;

    @Mock
    private GamePlayerRepository gamePlayerRepository;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        resolver = new GameParticipantUserIdResolver(gamePlayerRepository);
    }

    @Test
    void resolveParticipantUserIds_returnsThePlayersOfThatGame() {
        when(gamePlayerRepository.findUserIdsByGameId(1L)).thenReturn(Set.of(1L, 2L));
        when(gamePlayerRepository.findUserIdsByGameId(2L)).thenReturn(Set.of(3L));

        assertEquals(Set.of(1L, 2L), resolver.resolveParticipantUserIds(1L));
        assertEquals(Set.of(3L), resolver.resolveParticipantUserIds(2L));
    }
}
