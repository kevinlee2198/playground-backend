package com.wilton.playground.core.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class GameParticipantUserIdResolverTest {

    private GameParticipantUserIdResolver resolver;

    @Mock
    private TeamInstanceRepository teamInstanceRepository;

    @Mock
    private IndividualParticipantRepository individualParticipantRepository;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        resolver = new GameParticipantUserIdResolver(teamInstanceRepository, individualParticipantRepository);
    }

    @Nested
    class ResolveParticipantUserIds {

        @Test
        void teamOnly_returnsTeamPlayerUserIds() {
            when(teamInstanceRepository.findUserIdsByGameId(1L)).thenReturn(Set.of(1L, 2L));
            when(individualParticipantRepository.findUserIdsByGameId(1L)).thenReturn(Set.of());

            Set<Long> result = resolver.resolveParticipantUserIds(1L);

            assertEquals(Set.of(1L, 2L), result);
        }

        @Test
        void individualOnly_returnsIndividualParticipantUserIds() {
            when(teamInstanceRepository.findUserIdsByGameId(1L)).thenReturn(Set.of());
            when(individualParticipantRepository.findUserIdsByGameId(1L)).thenReturn(Set.of(10L, 11L));

            Set<Long> result = resolver.resolveParticipantUserIds(1L);

            assertEquals(Set.of(10L, 11L), result);
        }

        @Test
        void bothTeamAndIndividual_returnsCombinedUnion() {
            when(teamInstanceRepository.findUserIdsByGameId(1L)).thenReturn(Set.of(1L, 2L));
            when(individualParticipantRepository.findUserIdsByGameId(1L)).thenReturn(Set.of(3L));

            Set<Long> result = resolver.resolveParticipantUserIds(1L);

            assertEquals(Set.of(1L, 2L, 3L), result);
        }

        @Test
        void noParticipants_returnsEmptySet() {
            when(teamInstanceRepository.findUserIdsByGameId(1L)).thenReturn(Set.of());
            when(individualParticipantRepository.findUserIdsByGameId(1L)).thenReturn(Set.of());

            Set<Long> result = resolver.resolveParticipantUserIds(1L);

            assertTrue(result.isEmpty());
        }

        @Test
        void overlappingUserIds_deduplicatedInUnion() {
            when(teamInstanceRepository.findUserIdsByGameId(1L)).thenReturn(Set.of(1L, 2L));
            when(individualParticipantRepository.findUserIdsByGameId(1L)).thenReturn(Set.of(1L, 3L));

            Set<Long> result = resolver.resolveParticipantUserIds(1L);

            assertEquals(Set.of(1L, 2L, 3L), result);
        }

        @Test
        void differentGames_queriedIndependently() {
            when(teamInstanceRepository.findUserIdsByGameId(1L)).thenReturn(Set.of(1L));
            when(individualParticipantRepository.findUserIdsByGameId(1L)).thenReturn(Set.of());
            when(teamInstanceRepository.findUserIdsByGameId(2L)).thenReturn(Set.of(2L));
            when(individualParticipantRepository.findUserIdsByGameId(2L)).thenReturn(Set.of());

            Set<Long> game1Result = resolver.resolveParticipantUserIds(1L);
            Set<Long> game2Result = resolver.resolveParticipantUserIds(2L);

            assertEquals(Set.of(1L), game1Result);
            assertEquals(Set.of(2L), game2Result);
        }
    }
}
