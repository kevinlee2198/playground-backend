package com.wilton.playground.core.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.repository.GameAthleteRepository;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class GameAthleteUserIdResolverTest {

    private GameAthleteUserIdResolver resolver;

    @Mock
    private GameAthleteRepository gameAthleteRepository;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        resolver = new GameAthleteUserIdResolver(gameAthleteRepository);
    }

    @Test
    void resolveAthleteUserIds_returnsTheAccountsOfThatGame() {
        when(gameAthleteRepository.findUserIdsByGameId(1L)).thenReturn(Set.of(1L, 2L));
        when(gameAthleteRepository.findUserIdsByGameId(2L)).thenReturn(Set.of(3L));

        assertEquals(Set.of(1L, 2L), resolver.resolveAthleteUserIds(1L));
        assertEquals(Set.of(3L), resolver.resolveAthleteUserIds(2L));
    }

    @Test
    void resolvePlaceUserIds_alsoHasWhoCannotPlay() {
        when(gameAthleteRepository.findUserIdsByGameId(1L)).thenReturn(Set.of(1L));
        when(gameAthleteRepository.findPlaceUserIdsByGameId(1L)).thenReturn(Set.of(1L, 2L));

        assertEquals(Set.of(1L, 2L), resolver.resolvePlaceUserIds(1L));
    }
}
